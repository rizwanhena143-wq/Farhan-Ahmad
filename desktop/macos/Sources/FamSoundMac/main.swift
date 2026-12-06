import Foundation

@available(macOS 13.0, *)
@main
struct FamSoundMacMain {
    static func main() throws {
        let code = String(Int.random(in: 100000...999999))
        let hostName = Host.current().localizedName ?? "Mac"
        let encodedName = hostName.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "Mac"
        let qrUri = "famsound://pair?host=0.0.0.0&port=\(Fst1MacServer.controlPort)&code=\(code)&name=\(encodedName)&os=macOS"

        print("==============================================")
        print("   FAM SOUND TRACKER — macOS AUDIO HOST      ")
        print("==============================================")
        print("Pairing Code : \(code)")
        print("Control Port : \(Fst1MacServer.controlPort)")
        print("Pairing URI  : \(qrUri)")
        print("Note: Grant Screen Recording permission when prompted for ScreenCaptureKit system audio.")

        let audio = MacAudioEngine()
        let server = Fst1MacServer(audio: audio, pairingCode: code)
        try server.start()
        RunLoop.main.run()
    }
}
