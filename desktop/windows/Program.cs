using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using QRCoder;

namespace FamSoundWindows;

internal static class Program
{
    public static async Task Main()
    {
        string pairingCode = RandomNumberGenerator.GetInt32(100000, 999999).ToString();
        string localIp = GetPrimaryLanIp();
        string qrUri = $"famsound://pair?host={localIp}&port={Fst1Server.ControlPort}&code={pairingCode}&name={Uri.EscapeDataString(Environment.MachineName)}&os=Windows";

        Console.ForegroundColor = ConsoleColor.Magenta;
        Console.WriteLine("==============================================");
        Console.WriteLine("   FAM SOUND TRACKER — WINDOWS WASAPI HOST   ");
        Console.WriteLine("==============================================");
        Console.ResetColor();
        Console.WriteLine($"Host IP      : {localIp}");
        Console.WriteLine($"Control Port : {Fst1Server.ControlPort}");
        Console.WriteLine($"Pairing Code : {pairingCode}");
        Console.WriteLine($"Pairing URI  : {qrUri}\n");

        using var qrGenerator = new QRCodeGenerator();
        using var qrData = qrGenerator.CreateQrCode(qrUri, QRCodeGenerator.ECCLevel.Q);
        var asciiQr = new AsciiQRCode(qrData);
        Console.WriteLine(asciiQr.GetGraphic(1));

        using var audio = new WasapiAudioEngine();
        using var server = new Fst1Server(audio, pairingCode);
        await server.StartAsync();
    }

    private static string GetPrimaryLanIp()
    {
        try
        {
            using var sock = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, 0);
            sock.Connect("8.8.8.8", 65530);
            return ((IPEndPoint)sock.LocalEndPoint!).Address.ToString();
        }
        catch
        {
            return "127.0.0.1";
        }
    }
}
