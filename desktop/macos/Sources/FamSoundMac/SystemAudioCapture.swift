import AVFoundation
import CoreAudio
import Foundation
import ScreenCaptureKit

/// Captures macOS system audio using ScreenCaptureKit (macOS 13+) or microphone
/// via AVAudioEngine, outputting 48 kHz 16-bit stereo PCM16LE 10ms frames (1920 bytes).
@available(macOS 13.0, *)
final class MacAudioEngine: NSObject, SCStreamOutput {
    static let sampleRate = 48_000
    static let channels = 2
    static let frameBytes = 480 * channels * 2

    private var scStream: SCStream?
    private let audioEngine = AVAudioEngine()
    private var activeSource = "system"
    private var acc = Data()
    private let accLock = NSLock()

    var onPcmFrameReady: ((Data) -> Void)?

    func getSystemVolume() -> (volume: Float, muted: Bool) {
        var deviceID = AudioDeviceID(0)
        var size = UInt32(MemoryLayout<AudioDeviceID>.size)
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultOutputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &address, 0, nil, &size, &deviceID) == noErr else {
            return (0.85, false)
        }

        var vol: Float32 = 0.85
        var volSize = UInt32(MemoryLayout<Float32>.size)
        var volAddr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectGetPropertyData(deviceID, &volAddr, 0, nil, &volSize, &vol)

        var muteVal: UInt32 = 0
        var muteSize = UInt32(MemoryLayout<UInt32>.size)
        var muteAddr = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyMute,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectGetPropertyData(deviceID, &muteAddr, 0, nil, &muteSize, &muteVal)
        return (vol, muteVal != 0)
    }

    func setSystemVolume(volume: Float, muted: Bool) {
        var deviceID = AudioDeviceID(0)
        var size = UInt32(MemoryLayout<AudioDeviceID>.size)
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultOutputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &address, 0, nil, &size, &deviceID) == noErr else {
            return
        }

        var vol = Float32(max(0.0, min(1.0, volume)))
        var volAddr = AudioObjectPropertyAddress(
            mSelector: kAudioHardwareServiceDeviceProperty_VirtualMainVolume,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectSetPropertyData(deviceID, &volAddr, 0, nil, UInt32(MemoryLayout<Float32>.size), &vol)

        var muteVal: UInt32 = muted ? 1 : 0
        var muteAddr = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyMute,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        AudioObjectSetPropertyData(deviceID, &muteAddr, 0, nil, UInt32(MemoryLayout<UInt32>.size), &muteVal)
    }

    func start(source: String) async {
        await stop()
        activeSource = source
        if source == "mic" {
            startMicrophoneCapture()
        } else {
            await startSystemAudioCapture()
        }
    }

    private func startSystemAudioCapture() async {
        do {
            let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
            guard let display = content.displays.first else { return }

            let filter = SCContentFilter(display: display, excludingWindows: [])
            let config = SCStreamConfiguration()
            config.capturesAudio = true
            config.excludesCurrentProcessAudio = true
            config.sampleRate = Self.sampleRate
            config.channelCount = Self.channels
            config.width = 2
            config.height = 2

            let stream = SCStream(filter: filter, configuration: config, delegate: nil)
            let queue = DispatchQueue(label: "com.famsound.mac.audio", qos: .userInteractive)
            try stream.addStreamOutput(self, type: .audio, sampleHandlerQueue: queue)
            try await stream.startCapture()
            self.scStream = stream
        } catch {
            print("[macOS] ScreenCaptureKit audio start failed: \(error.localizedDescription)")
        }
    }

    private func startMicrophoneCapture() {
        let input = audioEngine.inputNode
        let hwFormat = input.outputFormat(forBus: 0)
        guard let targetFormat = AVAudioFormat(
            commonFormat: .pcmFormatInt16,
            sampleRate: Double(Self.sampleRate),
            channels: AVAudioChannelCount(Self.channels),
            interleaved: true
        ) else { return }

        let converter = AVAudioConverter(from: hwFormat, to: targetFormat)
        input.installTap(onBus: 0, bufferSize: 480, format: hwFormat) { [weak self] buffer, _ in
            guard let self, let converter else { return }
            let cap = AVAudioFrameCount(Double(buffer.frameLength) * (Double(Self.sampleRate) / hwFormat.sampleRate)) + 16
            guard let outBuf = AVAudioPCMBuffer(pcmFormat: targetFormat, frameCapacity: cap) else { return }
            var err: NSError?
            converter.convert(to: outBuf, error: &err) { _, outStatus in
                outStatus.pointee = .haveData
                return buffer
            }
            if let ch = outBuf.int16ChannelData?[0] {
                let bytes = Data(bytes: ch, count: Int(outBuf.frameLength) * Self.channels * 2)
                self.pushPcmBytes(bytes)
            }
        }
        try? audioEngine.start()
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .audio else { return }
        guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { return }
        var totalLength = 0
        var dataPtr: UnsafeMutablePointer<Int8>?
        CMBlockBufferGetDataPointer(blockBuffer, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &totalLength, dataPointerOut: &dataPtr)
        guard let dataPtr, totalLength > 0 else { return }

        // ScreenCaptureKit delivers Float32 PCM; convert to Int16 stereo interleaved
        let floatCount = totalLength / MemoryLayout<Float>.size
        let floatPtr = UnsafeRawPointer(dataPtr).bindMemory(to: Float.self, capacity: floatCount)
        var pcm16 = Data(capacity: floatCount * 2)
        for i in 0..<floatCount {
            let clamped = max(-1.0, min(1.0, floatPtr[i]))
            var sample = Int16(clamped * 32767.0).littleEndian
            withUnsafeBytes(of: &sample) { pcm16.append(contentsOf: $0) }
        }
        pushPcmBytes(pcm16)
    }

    private func pushPcmBytes(_ bytes: Data) {
        accLock.lock()
        acc.append(bytes)
        while acc.count >= Self.frameBytes {
            let frame = acc.prefix(Self.frameBytes)
            acc.removeFirst(Self.frameBytes)
            accLock.unlock()
            onPcmFrameReady?(Data(frame))
            accLock.lock()
        }
        accLock.unlock()
    }

    func stop() async {
        if let stream = scStream {
            try? await stream.stopCapture()
            scStream = nil
        }
        if audioEngine.isRunning {
            audioEngine.inputNode.removeTap(onBus: 0)
            audioEngine.stop()
        }
        accLock.lock()
        acc.removeAll()
        accLock.unlock()
    }
}
