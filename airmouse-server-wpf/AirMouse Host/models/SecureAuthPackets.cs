namespace AirMouse_Host.models
{
    /// <summary>Phone -> host, first message of the encrypted login (see net/SecureChannel.cs).</summary>
    internal class AuthHelloPacket
    {
        public string? Type { get; set; }
        public int Proto { get; set; }
        public string? DeviceName { get; set; }
        /// <summary>base64 of the ephemeral P-256 public key (SubjectPublicKeyInfo)</summary>
        public string? ClientPub { get; set; }
        /// <summary>base64 of 16 random bytes</summary>
        public string? ClientNonce { get; set; }
    }

    /// <summary>Host -> phone</summary>
    internal class AuthChallengePacket
    {
        public string Type { get; set; } = "auth_challenge";
        public string ServerPub { get; set; } = "";
        public string ServerNonce { get; set; } = "";
    }

    /// <summary>Phone -> host: proves that the phone knows the PIN without sending it.</summary>
    internal class AuthProofPacket
    {
        public string? Type { get; set; }
        public string? Proof { get; set; }
    }
}
