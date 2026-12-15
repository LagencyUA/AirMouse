using System.Security.Cryptography;
using System.Text;

namespace AirMouse_Host.net
{
    /// <summary>
    /// Login and encryption of the TCP channel ("protocol 2"). The PIN never travels over the network.
    ///
    ///   client -> host  auth_hello     DeviceName, ClientPub (P-256, SPKI), ClientNonce (16 random bytes)
    ///   host -> client  auth_challenge ServerPub, ServerNonce
    ///   client -> host  auth_proof     Proof
    ///   host -> client  plain AuthResponse{Success=false,...}  or  ENCRYPTED AuthResponse{Success=true,...}
    ///
    /// Both sides compute the ECDH secret of the two ephemeral keys and mix it with a key stretched from the PIN:
    ///
    ///   transcript = SHA256( lp(clientPub) | lp(serverPub) | lp(clientNonce) | lp(serverNonce) | lp(utf8 deviceName) )
    ///   pinKey     = PBKDF2-HMAC-SHA256(utf8 pin, salt = transcript, 10000 iterations, 32 bytes)
    ///   prk        = HMAC-SHA256(key = pinKey, data = ecdhSecret)
    ///   key(label) = HMAC-SHA256(key = prk, data = utf8 label | transcript | 0x01)
    ///
    /// The client proof is key("AirMouse v2 client proof"). It cannot be checked (or guessed offline) by someone who
    /// only watched the traffic: the ECDH secret is needed too. A host that does not know the PIN cannot produce the
    /// encrypted success message, so the phone knows it talks to the real host.
    /// After the login every line is AES-256-GCM encrypted with a key per direction and an implicit message counter
    /// (TCP keeps the order), sent as base64.
    /// </summary>
    internal static class AuthCrypto
    {
        public const int NonceSize = 16;
        public const int Pbkdf2Iterations = 10000;

        public const string LabelClientToHost = "AirMouse v2 client->host key";
        public const string LabelHostToClient = "AirMouse v2 host->client key";
        public const string LabelClientProof = "AirMouse v2 client proof";

        internal sealed record SessionKeys(byte[] ClientToHost, byte[] HostToClient, byte[] ClientProof);

        public static byte[] Transcript(byte[] clientPub, byte[] serverPub, byte[] clientNonce, byte[] serverNonce, string deviceName)
        {
            using var ms = new MemoryStream();
            Lp(ms, clientPub);
            Lp(ms, serverPub);
            Lp(ms, clientNonce);
            Lp(ms, serverNonce);
            Lp(ms, Encoding.UTF8.GetBytes(deviceName));
            return SHA256.HashData(ms.ToArray());
        }

        private static void Lp(Stream s, byte[] data)
        {
            s.WriteByte((byte)(data.Length >> 8));
            s.WriteByte((byte)data.Length);
            s.Write(data, 0, data.Length);
        }

        public static SessionKeys Derive(byte[] ecdhSecret, string pin, byte[] transcript)
        {
            byte[] pinKey = Rfc2898DeriveBytes.Pbkdf2(Encoding.UTF8.GetBytes(pin), transcript, Pbkdf2Iterations, HashAlgorithmName.SHA256, 32);
            byte[] prk = HMACSHA256.HashData(pinKey, ecdhSecret);
            return new SessionKeys(
                Expand(prk, LabelClientToHost, transcript),
                Expand(prk, LabelHostToClient, transcript),
                Expand(prk, LabelClientProof, transcript));
        }

        private static byte[] Expand(byte[] prk, string label, byte[] transcript)
        {
            byte[] l = Encoding.UTF8.GetBytes(label);
            byte[] data = new byte[l.Length + transcript.Length + 1];
            Buffer.BlockCopy(l, 0, data, 0, l.Length);
            Buffer.BlockCopy(transcript, 0, data, l.Length, transcript.Length);
            data[^1] = 1;
            return HMACSHA256.HashData(prk, data);
        }
    }

    /// <summary>Host side of the key exchange: one instance per connection attempt.</summary>
    internal sealed class HostHandshake : IDisposable
    {
        private readonly ECDiffieHellman ecdh = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
        public byte[] ServerPublicKey { get; }
        public byte[] ServerNonce { get; } = RandomNumberGenerator.GetBytes(AuthCrypto.NonceSize);

        public HostHandshake()
        {
            ServerPublicKey = ecdh.ExportSubjectPublicKeyInfo();
        }

        /// <summary>
        /// Checks the proof of the phone. On success returns the encrypted channel (host side),
        /// otherwise null (wrong PIN or malformed input).
        /// </summary>
        public SecureChannel? Complete(string pin, byte[] clientPublicKey, byte[] clientNonce, string deviceName, byte[] proof)
        {
            if (clientNonce.Length != AuthCrypto.NonceSize || proof.Length != 32) return null;

            byte[] secret;
            try
            {
                using var peer = ECDiffieHellman.Create();
                peer.ImportSubjectPublicKeyInfo(clientPublicKey, out _);
                if (peer.KeySize != 256) return null;
                secret = ecdh.DeriveRawSecretAgreement(peer.PublicKey);
            }
            catch (Exception ex) when (ex is CryptographicException || ex is ArgumentException)
            {
                return null;
            }

            byte[] transcript = AuthCrypto.Transcript(clientPublicKey, ServerPublicKey, clientNonce, ServerNonce, deviceName);
            var keys = AuthCrypto.Derive(secret, pin, transcript);
            if (!CryptographicOperations.FixedTimeEquals(keys.ClientProof, proof)) return null;

            return new SecureChannel(sendKey: keys.HostToClient, receiveKey: keys.ClientToHost);
        }

        public void Dispose() => ecdh.Dispose();
    }

    /// <summary>AES-256-GCM, one key and one implicit counter per direction. Lines are base64 of ciphertext|tag.</summary>
    internal sealed class SecureChannel
    {
        private readonly byte[] sendKey;
        private readonly byte[] receiveKey;
        private ulong sendCounter;
        private ulong receiveCounter;
        private readonly object sendLock = new();

        public SecureChannel(byte[] sendKey, byte[] receiveKey)
        {
            this.sendKey = sendKey;
            this.receiveKey = receiveKey;
        }

        public string Encrypt(string line)
        {
            byte[] plain = Encoding.UTF8.GetBytes(line);
            byte[] output = new byte[plain.Length + 16];
            lock (sendLock)
            {
                using var gcm = new AesGcm(sendKey, 16);
                gcm.Encrypt(Nonce(sendCounter++), plain, output.AsSpan(0, plain.Length), output.AsSpan(plain.Length, 16));
            }
            return Convert.ToBase64String(output);
        }

        /// <summary>Only the reader thread calls this. Null = not a valid message (tampered, wrong order, garbage).</summary>
        public string? Decrypt(string line)
        {
            try
            {
                byte[] data = Convert.FromBase64String(line);
                if (data.Length < 16) return null;
                int n = data.Length - 16;
                byte[] plain = new byte[n];
                using var gcm = new AesGcm(receiveKey, 16);
                gcm.Decrypt(Nonce(receiveCounter), data.AsSpan(0, n), data.AsSpan(n, 16), plain);
                receiveCounter++;
                return Encoding.UTF8.GetString(plain);
            }
            catch (Exception ex) when (ex is FormatException || ex is CryptographicException)
            {
                return null;
            }
        }

        private static byte[] Nonce(ulong counter)
        {
            byte[] nonce = new byte[12];
            for (int i = 0; i < 8; i++) nonce[11 - i] = (byte)(counter >> (8 * i));
            return nonce;
        }
    }
}
