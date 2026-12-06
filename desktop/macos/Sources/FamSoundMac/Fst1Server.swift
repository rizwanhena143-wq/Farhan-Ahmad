import CryptoKit
import Foundation
import Network

@available(macOS 13.0, *)
final class Fst1MacServer {
    static let discoveryPort: UInt16 = 49150
    static let controlPort: UInt16 = 49151
    static let audioPort: UInt16 = 49152

    private let audio: MacAudioEngine
    private let pairingCode: String
    private let hostName = Host.current().localizedName ?? "Mac"
    private let queue = DispatchQueue(label: "com.famsound.mac.server")

    private var sessionKey: SymmetricKey?
    private var streaming = false
    private var encryptAudio = true
    private var streamMode = "udp"
    private var udpConn: NWConnection?
    private var tcpAudioConn: NWConnection?
    private var seq: UInt32 = 0

    init(audio: MacAudioEngine, pairingCode: String) {
        self.audio = audio
        self.pairingCode = pairingCode
        self.audio.onPcmFrameReady = { [weak self] frame in
            self?.sendAudioFrame(frame)
        }
    }

    func start() throws {
        startDiscoveryBeacon()
        try startTcpAudioListener()
        try startControlListener()
    }

    private func startDiscoveryBeacon() {
        let params = NWParameters.udp
        params.allowLocalEndpointReuse = true
        let conn = NWConnection(host: "255.255.255.255", port: NWEndpoint.Port(rawValue: Self.discoveryPort)!, using: params)
        conn.start(queue: queue)

        let beaconDict: [String: Any] = [
            "proto": "FST1",
            "name": hostName,
            "os": "macOS ScreenCaptureKit",
            "controlPort": Int(Self.controlPort),
            "audioPort": Int(Self.audioPort),
            "requiresCode": true
        ]
        let data = (try? JSONSerialization.data(withJSONObject: beaconDict)) ?? Data()

        Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { _ in
            conn.send(content: data, completion: .contentProcessed { _ in })
        }
    }

    private func startTcpAudioListener() throws {
        let listener = try NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: Self.audioPort)!)
        listener.newConnectionHandler = { [weak self] conn in
            conn.start(queue: self?.queue ?? .main)
            self?.tcpAudioConn = conn
        }
        listener.start(queue: queue)
    }

    private func startControlListener() throws {
        let listener = try NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: Self.controlPort)!)
        listener.newConnectionHandler = { [weak self] conn in
            self?.handleControlConnection(conn)
        }
        listener.start(queue: queue)
        print("[FST1] macOS server listening on TCP \(Self.controlPort) & UDP/TCP \(Self.audioPort)")
    }

    private func handleControlConnection(_ conn: NWConnection) {
        conn.start(queue: queue)
        readFrame(conn) { [weak self] helloData in
            guard let self,
                  let hello = try? JSONSerialization.jsonObject(with: helloData) as? [String: Any],
                  let ecPubB64 = hello["ecPub"] as? String,
                  let clientNonceB64 = hello["clientNonce"] as? String,
                  let proofB64 = hello["proof"] as? String,
                  let clientPubDer = Data(base64Encoded: ecPubB64),
                  let clientNonce = Data(base64Encoded: clientNonceB64),
                  let proof = Data(base64Encoded: proofB64) else {
                conn.cancel()
                return
            }

            let macKey = SymmetricKey(data: Data(self.pairingCode.utf8))
            var hmac = HMAC<SHA256>(key: macKey)
            hmac.update(data: clientNonce)
            hmac.update(data: clientPubDer)
            let expected = Data(hmac.finalize())
            guard expected == proof else {
                self.writeFrame(conn, key: nil, obj: ["type": "error", "message": "Invalid pairing code"])
                conn.cancel()
                return
            }

            guard let peerPub = try? P256.KeyAgreement.PublicKey(derRepresentation: clientPubDer) else {
                conn.cancel()
                return
            }
            let serverPriv = P256.KeyAgreement.PrivateKey()
            guard let shared = try? serverPriv.sharedSecretFromKeyAgreement(with: peerPub) else {
                conn.cancel()
                return
            }
            let serverNonce = Data((0..<16).map { _ in UInt8.random(in: 0...255) })
            let derived = shared.hkdfDerivedSymmetricKey(
                using: SHA256.self,
                salt: clientNonce + serverNonce,
                sharedInfo: Data("FST1-AES256-GCM".utf8),
                outputByteCount: 32
            )
            self.sessionKey = derived

            let (vol, muted) = self.audio.getSystemVolume()
            self.writeFrame(conn, key: nil, obj: [
                "type": "hello_ack",
                "sessionId": UUID().uuidString,
                "desktopName": self.hostName,
                "os": "macOS ScreenCaptureKit",
                "ecPub": serverPriv.publicKey.derRepresentation.base64EncodedString(),
                "serverNonce": serverNonce.base64EncodedString(),
                "audioPort": Int(Self.audioPort),
                "sampleRate": MacAudioEngine.sampleRate,
                "channels": MacAudioEngine.channels,
                "frameMs": 10,
                "laptopVolume": vol,
                "laptopMuted": muted
            ])

            let remoteHost: NWEndpoint.Host? = {
                if case let .hostPort(host, _) = conn.endpoint { return host }
                return nil
            }()

            self.loopReadCommands(conn, key: derived, remoteHost: remoteHost)
        }
    }

    private func loopReadCommands(_ conn: NWConnection, key: SymmetricKey, remoteHost: NWEndpoint.Host?) {
        readFrame(conn) { [weak self] data in
            guard let self else { return }
            if let msg = self.decodeJson(key: key, data: data), let type = msg["type"] as? String {
                switch type {
                case "sync_ping":
                    let t2 = Self.monotonicMicros()
                    let t1 = msg["t1Us"] as? Int64 ?? 0
                    self.writeFrame(conn, key: key, obj: [
                        "type": "sync_pong",
                        "t1Us": t1,
                        "t2Us": t2,
                        "t3Us": Self.monotonicMicros()
                    ])
                case "start_stream":
                    self.streamMode = msg["mode"] as? String ?? "udp"
                    self.encryptAudio = msg["encryptAudio"] as? Bool ?? true
                    let udpPort = UInt16(msg["udpPort"] as? Int ?? Int(Self.audioPort))
                    if let remoteHost, self.streamMode == "udp" {
                        let c = NWConnection(host: remoteHost, port: NWEndpoint.Port(rawValue: udpPort)!, using: .udp)
                        c.start(queue: self.queue)
                        self.udpConn = c
                    }
                    let src = msg["source"] as? String ?? "system"
                    Task {
                        await self.audio.start(source: src)
                        self.streaming = true
                    }
                case "stop_stream":
                    self.streaming = false
                    Task { await self.audio.stop() }
                case "set_laptop_volume":
                    let vol = Float(msg["volume"] as? Double ?? 0.85)
                    let muted = msg["muted"] as? Bool ?? false
                    self.audio.setSystemVolume(volume: vol, muted: muted)
                case "set_source":
                    let src = msg["source"] as? String ?? "system"
                    Task { await self.audio.start(source: src) }
                default:
                    break
                }
            }
            self.loopReadCommands(conn, key: key, remoteHost: remoteHost)
        }
    }

    private func sendAudioFrame(_ pcm: Data) {
        guard streaming else { return }
        seq &+= 1
        let curSeq = seq
        let tsUs = Self.monotonicMicros()
        let key = encryptAudio ? sessionKey : nil
        let flags: UInt8 = key != nil ? 0x01 : 0x00

        var aad = Data("FST1".utf8)
        aad.append(1)
        aad.append(flags)
        var beSeq = curSeq.bigEndian
        withUnsafeBytes(of: &beSeq) { aad.append(contentsOf: $0) }
        var beTs = tsUs.bigEndian
        withUnsafeBytes(of: &beTs) { aad.append(contentsOf: $0) }

        let payload: Data
        if let key {
            var ivData = Data("FST".utf8)
            ivData.append(0x4C)
            var beSeq64 = UInt64(curSeq).bigEndian
            withUnsafeBytes(of: &beSeq64) { ivData.append(contentsOf: $0) }
            guard let nonce = try? AES.GCM.Nonce(data: ivData),
                  let sealed = try? AES.GCM.seal(pcm, using: key, nonce: nonce, authenticating: aad) else { return }
            payload = sealed.ciphertext + sealed.tag
        } else {
            payload = pcm
        }

        var packet = aad
        var beLen = UInt16(payload.count).bigEndian
        withUnsafeBytes(of: &beLen) { packet.append(contentsOf: $0) }
        packet.append(payload)

        if streamMode == "tcp", let tcpAudioConn {
            var frameLen = UInt32(packet.count).bigEndian
            var framed = Data()
            withUnsafeBytes(of: &frameLen) { framed.append(contentsOf: $0) }
            framed.append(packet)
            tcpAudioConn.send(content: framed, completion: .contentProcessed { _ in })
        } else if let udpConn {
            udpConn.send(content: packet, completion: .contentProcessed { _ in })
        }
    }

    private func readFrame(_ conn: NWConnection, completion: @escaping (Data) -> Void) {
        conn.receive(minimumIncompleteLength: 4, maximumLength: 4) { lenData, _, _, err in
            guard err == nil, let lenData, lenData.count == 4 else { return }
            let len = Int(lenData.withUnsafeBytes { $0.load(as: UInt32.self).bigEndian })
            guard len > 0, len < 1_048_576 else { return }
            conn.receive(minimumIncompleteLength: len, maximumLength: len) { body, _, _, err2 in
                guard err2 == nil, let body, body.count == len else { return }
                completion(body)
            }
        }
    }

    private func writeFrame(_ conn: NWConnection, key: SymmetricKey?, obj: [String: Any]) {
        guard let raw = try? JSONSerialization.data(withJSONObject: obj) else { return }
        let outBytes: Data
        if let key, let sealed = try? AES.GCM.seal(raw, using: key) {
            let wrapper: [String: Any] = [
                "enc": true,
                "iv": Data(sealed.nonce).base64EncodedString(),
                "ct": (sealed.ciphertext + sealed.tag).base64EncodedString()
            ]
            outBytes = (try? JSONSerialization.data(withJSONObject: wrapper)) ?? raw
        } else {
            outBytes = raw
        }
        var len = UInt32(outBytes.count).bigEndian
        var packet = Data()
        withUnsafeBytes(of: &len) { packet.append(contentsOf: $0) }
        packet.append(outBytes)
        conn.send(content: packet, completion: .contentProcessed { _ in })
    }

    private func decodeJson(key: SymmetricKey, data: Data) -> [String: Any]? {
        guard let outer = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        if outer["enc"] as? Bool != true { return outer }
        guard let ivB64 = outer["iv"] as? String,
              let ctB64 = outer["ct"] as? String,
              let ivData = Data(base64Encoded: ivB64),
              let ctData = Data(base64Encoded: ctB64),
              ctData.count > 16,
              let nonce = try? AES.GCM.Nonce(data: ivData),
              let box = try? AES.GCM.SealedBox(nonce: nonce, ciphertext: ctData.dropLast(16), tag: ctData.suffix(16)),
              let pt = try? AES.GCM.open(box, using: key) else { return nil }
        return try? JSONSerialization.jsonObject(with: pt) as? [String: Any]
    }

    private static func monotonicMicros() -> Int64 {
        Int64(DispatchTime.now().uptimeNanoseconds / 1_000)
    }
}
