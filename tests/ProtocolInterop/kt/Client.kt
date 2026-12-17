package com.lagency.airmouse.network
import java.net.Socket
fun field(json: String, name: String) = Regex("\"$name\":\"([^\"]*)\"").find(json)!!.groupValues[1].replace("\\u002B", "+").replace("\\u003D", "=")
fun main(args: Array<String>) {
    val pin = args[0]
    val s = Socket("127.0.0.1", 5599)
    val rd = s.getInputStream().bufferedReader(); val wr = s.getOutputStream()
    fun send(t: String) { wr.write((t + "\n").toByteArray()); wr.flush() }
    val key = AuthCrypto.newKey(); val cn = AuthCrypto.newNonce(); val dev = "Pixel Ünï 7"
    send("{\"Type\":\"auth_hello\",\"Proto\":2,\"DeviceName\":\"$dev\",\"ClientPub\":\"${key.publicKey.b64()}\",\"ClientNonce\":\"${cn.b64()}\"}")
    val ch = rd.readLine()
    val spub = field(ch, "ServerPub").fromB64(); val sn = field(ch, "ServerNonce").fromB64()
    val t0 = System.nanoTime()
    val tr = AuthCrypto.transcript(key.publicKey, spub, cn, sn, dev)
    val keys = AuthCrypto.derive(AuthCrypto.sharedSecret(key.privateKey, spub), pin, tr)
    println("derive ms: " + (System.nanoTime() - t0) / 1_000_000)
    send("{\"Type\":\"auth_proof\",\"Proof\":\"${keys.clientProof.b64()}\"}")
    val resp = rd.readLine()
    if (resp.startsWith("{")) { println("kotlin: plain response: $resp"); return }
    val chan = SecureChannel(keys.clientToHost, keys.hostToClient)
    println("kotlin: " + chan.decrypt(resp))
    for (m in listOf("{\"Action\":\"key_press\"}", "тест ✓ 日本語 \"quote\"", "x".repeat(5000))) {
        send(chan.encrypt(m)); val back = chan.decrypt(rd.readLine())
        println("kotlin echo ok=" + (back == "ECHO:$m"))
    }
}
