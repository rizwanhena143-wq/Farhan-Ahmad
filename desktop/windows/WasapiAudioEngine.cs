using System.Collections.Concurrent;
using NAudio.CoreAudioApi;
using NAudio.Wave;
using NAudio.Wave.SampleProviders;

namespace FamSoundWindows;

/// <summary>
/// Captures Windows system audio via WASAPI Loopback (48 kHz 16-bit Stereo PCM, 10ms frames)
/// and controls the default Windows playback endpoint volume & mute state.
/// </summary>
public sealed class WasapiAudioEngine : IDisposable
{
    public const int SampleRate = 48_000;
    public const int Channels = 2;
    public const int FrameBytes = 480 * Channels * 2; // 10ms = 1920 bytes

    private readonly MMDeviceEnumerator _enumerator = new();
    private WasapiLoopbackCapture? _loopback;
    private WaveInEvent? _micCapture;
    private BufferedWaveProvider? _loopbackResampleBuffer;
    private ISampleProvider? _loopbackResampler;

    private string _activeSource = "system";
    private readonly object _lock = new();
    private readonly ConcurrentQueue<byte[]> _frameQueue = new();
    private byte[] _accumulator = new byte[FrameBytes];
    private int _accOffset = 0;

    public event Action<byte[]>? OnPcmFrameReady;

    public (float Volume, bool Muted) GetSystemVolume()
    {
        try
        {
            using var device = _enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            return (device.AudioEndpointVolume.MasterVolumeLevelScalar, device.AudioEndpointVolume.Mute);
        }
        catch
        {
            return (0.85f, false);
        }
    }

    public void SetSystemVolume(float volume, bool muted)
    {
        try
        {
            using var device = _enumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);
            device.AudioEndpointVolume.MasterVolumeLevelScalar = Math.Clamp(volume, 0f, 1f);
            device.AudioEndpointVolume.Mute = muted;
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[WASAPI] Volume update failed: {ex.Message}");
        }
    }

    public void SetSource(string source)
    {
        lock (_lock)
        {
            _activeSource = source;
            StopCapture();
            StartCapture();
        }
    }

    public void StartCapture()
    {
        lock (_lock)
        {
            if (_activeSource is "system" or "mixed")
            {
                StartWasapiLoopback();
            }
            if (_activeSource == "mic")
            {
                StartMicCapture();
            }
        }
    }

    private void StartWasapiLoopback()
    {
        if (_loopback != null) return;
        _loopback = new WasapiLoopbackCapture();
        var srcFormat = _loopback.WaveFormat;
        _loopbackResampleBuffer = new BufferedWaveProvider(srcFormat)
        {
            DiscardOnBufferOverflow = true,
            BufferDuration = TimeSpan.FromMilliseconds(200)
        };

        ISampleProvider sampleProvider = _loopbackResampleBuffer.ToSampleProvider();
        if (srcFormat.Channels == 1)
        {
            sampleProvider = new MonoToStereoSampleProvider(sampleProvider);
        }
        if (srcFormat.SampleRate != SampleRate)
        {
            sampleProvider = new WdlResamplingSampleProvider(sampleProvider, SampleRate);
        }
        _loopbackResampler = sampleProvider;

        _loopback.DataAvailable += (_, e) =>
        {
            if (e.BytesRecorded <= 0 || _loopbackResampleBuffer == null || _loopbackResampler == null) return;
            _loopbackResampleBuffer.AddSamples(e.Buffer, 0, e.BytesRecorded);
            DrainResamplerToFrames();
        };

        _loopback.StartRecording();
    }

    private void StartMicCapture()
    {
        if (_micCapture != null) return;
        _micCapture = new WaveInEvent
        {
            WaveFormat = new WaveFormat(SampleRate, 16, Channels),
            BufferMilliseconds = 10
        };
        _micCapture.DataAvailable += (_, e) =>
        {
            if (e.BytesRecorded > 0)
            {
                EmitChunkedPcm(e.Buffer, e.BytesRecorded);
            }
        };
        _micCapture.StartRecording();
    }

    private void DrainResamplerToFrames()
    {
        if (_loopbackResampler == null) return;
        var floatBuf = new float[480 * Channels];
        var pcmBuf = new byte[FrameBytes];
        while (true)
        {
            int read = _loopbackResampler.Read(floatBuf, 0, floatBuf.Length);
            if (read <= 0) break;
            for (int i = 0; i < read; i++)
            {
                short s = (short)Math.Clamp(floatBuf[i] * 32767f, short.MinValue, short.MaxValue);
                pcmBuf[i * 2] = (byte)(s & 0xFF);
                pcmBuf[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
            }
            EmitChunkedPcm(pcmBuf, read * 2);
            if (read < floatBuf.Length) break;
        }
    }

    private void EmitChunkedPcm(byte[] data, int length)
    {
        int offset = 0;
        while (offset < length)
        {
            int copy = Math.Min(FrameBytes - _accOffset, length - offset);
            Buffer.BlockCopy(data, offset, _accumulator, _accOffset, copy);
            _accOffset += copy;
            offset += copy;
            if (_accOffset == FrameBytes)
            {
                var frame = new byte[FrameBytes];
                Buffer.BlockCopy(_accumulator, 0, frame, 0, FrameBytes);
                _accOffset = 0;
                OnPcmFrameReady?.Invoke(frame);
            }
        }
    }

    public void StopCapture()
    {
        try { _loopback?.StopRecording(); } catch { }
        _loopback?.Dispose();
        _loopback = null;

        try { _micCapture?.StopRecording(); } catch { }
        _micCapture?.Dispose();
        _micCapture = null;
        _accOffset = 0;
    }

    public void Dispose()
    {
        StopCapture();
        _enumerator.Dispose();
    }
}
