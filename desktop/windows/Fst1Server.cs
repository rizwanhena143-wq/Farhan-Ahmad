using System.Buffers.Binary;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace FamSoundWindows;

public sealed class Fst1Server : IDisposable
{
    public const int DiscoveryPort = 49150;
    public const int ControlPort = 49151;
    public const int AudioPort = 49152;

    private readonly WasapiAudioEngine _audio;
    private readonly string _pairingCode;
    private readonly string _hostName = Environment.MachineName;
    private readonly CancellationTokenSource _cts = new();

    private byte[]? _sessionKey;
    private bool _streaming;
    private bool _encryptAudio = true;
    private string _streamMode = "udp";
    private IPEndPoint? _androidUdpEndpoint;
    private UdpClient? _udpAudioSender;
    private BinaryWriter? _tcpAudioWriter;
    private TcpClient? _tcpAudioClient;
    private uint _seq = 0;
    private readonly object _streamLock = new();

    public Fst1Server(WasapiAudioEngine audio, string pairingCode)
    {
        _audio = audio;
        _pairingCode = pairingCode;
        _audio.OnPcmFrameReady += HandlePcmFrame;
    }

    public async Task StartAsync()
    {
        var discoveryTask = RunDiscoveryBeaconAsync(_cts.Token);
        var tcpAudioTask = RunTcpAudioListenerAsync(_cts.Token);
        var controlTask = RunControlListenerAsync(_cts.Token);
        await Task.WhenAll(discoveryTask, tcpAudioTask, controlTask);
    }

    private async Task RunDiscoveryBeaconAsync(CancellationToken ct)
    {
        using var udp = new UdpClient { EnableBroadcast = true };
        var payload = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(new
        {
            proto = "FST1",
            name = _hostName,
            os = "Windows WASAPI",
            controlPort = ControlPort,
            audioPort = AudioPort,
            requiresCode = true
        }));
        var broadcastEp = new IPEndPoint(IPAddress.Broadcast, DiscoveryPort);

        while (!ct.IsCancellationRequested)
        {
            try
            {
                await udp.SendAsync(payload, payload.Length, broadcastEp);
            }
            catch { }
            await Task.Delay(1500, ct);
        }
    }

    private async Task RunTcpAudioListenerAsync(CancellationToken ct)
    {
        var listener = new TcpListener(IPAddress.Any, AudioPort);
        listener.Start();
        while (!ct.IsCancellationRequested)
        {
            var client = await listener.AcceptTcpClientAsync(ct);
            client.NoDelay = true;
            lock (_streamLock)
            {
                _tcpAudioClient?.Dispose();
                _tcpAudioClient = client;
                _tcpAudioWriter = new BinaryWriter(client.GetStream());
            }
        }
    }

    private async Task RunControlListenerAsync(CancellationToken ct)
    {
        var listener = new TcpListener(IPAddress.Any, ControlPort);
        listener.Start();
        Console.WriteLine($"[FST1] Listening on TCP {ControlPort} (Control) & UDP/TCP {AudioPort} (Audio)");

        while (!ct.IsCancellationRequested)
        {
            var client = await listener.AcceptTcpClientAsync(ct);
            _ = Task.Run(() => HandleClientSessionAsync(client, ct), ct);
        }
    }

    private async Task HandleClientSessionAsync(TcpClient client, CancellationToken ct)
    {
        client.NoDelay = true;
        var remoteIp = ((IPEndPoint)client.Client.RemoteEndPoint!).Address;
        using var stream = client.GetStream();
        using var reader = new BinaryReader(stream, Encoding.UTF8, leaveOpen: true);
        using var writer = new BinaryWriter(stream, Encoding.UTF8, leaveOpen: true);

        try
        {
            var helloBytes = ReadFrame(reader);
            var hello = JsonNode.Parse(helloBytes)!.AsObject();
            var clientPubB64 = hello["ecPub"]!.GetValue<string>();
            var clientNonce = Convert.FromBase64String(hello["clientNonce"]!.GetValue<string>());
            var proof = Convert.FromBase64String(hello["proof"]!.GetValue<string>());
            var clientPubDer = Convert.FromBase64String(clientPubB64);

            // Verify pairing code HMAC
            using var hmac = new HMACSHA256(Encoding.UTF8.GetBytes(_pairingCode));
            hmac.TransformBlock(clientNonce, 0, clientNonce.Length, null, 0);
            hmac.TransformFinalBlock(clientPubDer, 0, clientPubDer.Length);
            if (!CryptographicOperations.FixedTimeEquals(proof, hmac.Hash!))
            {
                WriteFrame(writer, null, new JsonObject
                {
                    ["type"] = "error",
                    ["message"] = "Invalid pairing code"
                });
                return;
            }

            using var ecdh = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);
            using var peerEcdh = ECDiffieHellman.Create();
            peerEcdh.ImportSubjectPublicKeyInfo(clientPubDer, out _);
            var sharedSecret = ecdh.DeriveRawSecretAgreement(peerEcdh.PublicKey);

            var serverNonce = RandomNumberGenerator.GetBytes(16);
            var salt = clientNonce.Concat(serverNonce).ToArray();
            var sessionKey = HKDF.DeriveKey(
                HashAlgorithmName.SHA256,
                sharedSecret,
                32,
                salt,
                Encoding.UTF8.GetBytes("FST1-AES256-GCM"));
            _sessionKey = sessionKey;

            var (vol, muted) = _audio.GetSystemVolume();
            WriteFrame(writer, null, new JsonObject
            {
                ["type"] = "hello_ack",
                ["sessionId"] = Guid.NewGuid().ToString(),
                ["desktopName"] = _hostName,
                ["os"] = "Windows WASAPI",
                ["ecPub"] = Convert.ToBase64String(ecdh.ExportSubjectPublicKeyInfo()),
                ["serverNonce"] = Convert.ToBase64String(serverNonce),
                ["audioPort"] = AudioPort,
                ["sampleRate"] = WasapiAudioEngine.SampleRate,
                ["channels"] = WasapiAudioEngine.Channels,
                ["frameMs"] = 10,
                ["laptopVolume"] = vol,
                ["laptopMuted"] = muted
            });

            Console.WriteLine($"[FST1] Paired with {hello["deviceName"]} ({remoteIp})");

            while (!ct.IsCancellationRequested && client.Connected)
            {
                var frame = ReadFrame(reader);
                var msg = DecodeJson(sessionKey, frame);
                var type = msg["type"]?.GetValue<string>();
                switch (type)
                {
                    case "sync_ping":
                        long t2Us = GetMonotonicMicros();
                        long t1Us = msg["t1Us"]!.GetValue<long>();
                        WriteFrame(writer, sessionKey, new JsonObject
                        {
                            ["type"] = "sync_pong",
                            ["t1Us"] = t1Us,
                            ["t2Us"] = t2Us,
                            ["t3Us"] = GetMonotonicMicros()
                        });
                        break;

                    case "start_stream":
                        _streamMode = msg["mode"]?.GetValue<string>() ?? "udp";
                        _encryptAudio = msg["encryptAudio"]?.GetValue<bool>() ?? true;
                        int udpPort = msg["udpPort"]?.GetValue<int>() ?? AudioPort;
                        _androidUdpEndpoint = new IPEndPoint(remoteIp, udpPort);
                        _udpAudioSender ??= new UdpClient();
                        _audio.SetSource(msg["source"]?.GetValue<string>() ?? "system");
                        _streaming = true;
                        break;

                    case "stop_stream":
                        _streaming = false;
                        _audio.StopCapture();
                        break;

                    case "set_laptop_volume":
                        float newVol = (float)(msg["volume"]?.GetValue<double>() ?? 0.85);
                        bool newMute = msg["muted"]?.GetValue<bool>() ?? false;
                        _audio.SetSystemVolume(newVol, newMute);
                        break;

                    case "set_source":
                        _audio.SetSource(msg["source"]?.GetValue<string>() ?? "system");
                        break;
                }
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[FST1] Session ended: {ex.Message}");
        }
        finally
        {
            _streaming = false;
            _audio.StopCapture();
        }
    }

    private void HandlePcmFrame(byte[] pcmBytes)
    {
        if (!_streaming) return;
        byte[]? key = _encryptAudio ? _sessionKey : null;
        uint seq = Interlocked.Increment(ref _seq);
        long tsUs = GetMonotonicMicros();

        byte flags = key != null ? (byte)0x01 : (byte)0x00;
        byte[] aadHeader = new byte[18];
        Encoding.ASCII.GetBytes("FST1", aadHeader.AsSpan(0, 4));
        aadHeader[4] = 1;
        aadHeader[5] = flags;
        BinaryPrimitives.WriteUInt32BigEndian(aadHeader.AsSpan(6, 4), seq);
        BinaryPrimitives.WriteInt64BigEndian(aadHeader.AsSpan(10, 8), tsUs);

        byte[] payload;
        if (key != null)
        {
            byte[] iv = new byte[12];
            iv[0] = (byte)'F'; iv[1] = (byte)'S'; iv[2] = (byte)'T'; iv[3] = 0x4C;
            BinaryPrimitives.WriteInt64BigEndian(iv.AsSpan(4, 8), seq);
            payload = new byte[pcmBytes.Length + 16];
            using var gcm = new AesGcm(key, 16);
            gcm.Encrypt(iv, pcmBytes, payload.AsSpan(0, pcmBytes.Length), payload.AsSpan(pcmBytes.Length, 16), aadHeader);
        }
        else
        {
            payload = pcmBytes;
        }

        byte[] packet = new byte[20 + payload.Length];
        Buffer.BlockCopy(aadHeader, 0, packet, 0, 18);
        BinaryPrimitives.WriteUInt16BigEndian(packet.AsSpan(18, 2), (ushort)payload.Length);
        Buffer.BlockCopy(payload, 0, packet, 20, payload.Length);

        try
        {
            if (_streamMode == "tcp")
            {
                lock (_streamLock)
                {
                    if (_tcpAudioWriter != null)
                    {
                        byte[] lenPrefix = new byte[4];
                        BinaryPrimitives.WriteInt32BigEndian(lenPrefix, packet.Length);
                        _tcpAudioWriter.Write(lenPrefix);
                        _tcpAudioWriter.Write(packet);
                        _tcpAudioWriter.Flush();
                    }
                }
            }
            else if (_udpAudioSender != null && _androidUdpEndpoint != null)
            {
                _udpAudioSender.Send(packet, packet.Length, _androidUdpEndpoint);
            }
        }
        catch { }
    }

    private static byte[] ReadFrame(BinaryReader reader)
    {
        byte[] lenBytes = reader.ReadBytes(4);
        if (lenBytes.Length < 4) throw new EndOfStreamException();
        int len = BinaryPrimitives.ReadInt32BigEndian(lenBytes);
        return reader.ReadBytes(len);
    }

    private static void WriteFrame(BinaryWriter writer, byte[]? key, JsonObject json)
    {
        byte[] raw = Encoding.UTF8.GetBytes(json.ToJsonString());
        byte[] outBytes;
        if (key == null)
        {
            outBytes = raw;
        }
        else
        {
            byte[] iv = RandomNumberGenerator.GetBytes(12);
            byte[] ct = new byte[raw.Length + 16];
            using var gcm = new AesGcm(key, 16);
            gcm.Encrypt(iv, raw, ct.AsSpan(0, raw.Length), ct.AsSpan(raw.Length, 16));
            var wrapper = new JsonObject
            {
                ["enc"] = true,
                ["iv"] = Convert.ToBase64String(iv),
                ["ct"] = Convert.ToBase64String(ct)
            };
            outBytes = Encoding.UTF8.GetBytes(wrapper.ToJsonString());
        }

        byte[] lenBytes = new byte[4];
        BinaryPrimitives.WriteInt32BigEndian(lenBytes, outBytes.Length);
        writer.Write(lenBytes);
        writer.Write(outBytes);
        writer.Flush();
    }

    private static JsonObject DecodeJson(byte[] key, byte[] raw)
    {
        var outer = JsonNode.Parse(raw)!.AsObject();
        if (outer["enc"]?.GetValue<bool>() != true) return outer;
        byte[] iv = Convert.FromBase64String(outer["iv"]!.GetValue<string>());
        byte[] ctAndTag = Convert.FromBase64String(outer["ct"]!.GetValue<string>());
        int ctLen = ctAndTag.Length - 16;
        byte[] pt = new byte[ctLen];
        using var gcm = new AesGcm(key, 16);
        gcm.Decrypt(iv, ctAndTag.AsSpan(0, ctLen), ctAndTag.AsSpan(ctLen, 16), pt);
        return JsonNode.Parse(pt)!.AsObject();
    }

    private static long GetMonotonicMicros() =>
        (long)(Stopwatch.GetTimestamp() * (1_000_000.0 / Stopwatch.Frequency));

    public void Dispose()
    {
        _cts.Cancel();
        _udpAudioSender?.Dispose();
        _tcpAudioClient?.Dispose();
    }
}
