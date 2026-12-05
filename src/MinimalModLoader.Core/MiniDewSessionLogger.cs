using System.Text;
using System.Text.Json;

namespace MinimalModLoader.Core;

/// <summary>
/// Writes StardewModdingAPI-style structured session logs for MiniDew
/// (default: /storage/emulated/0/DewM/Logs/MiniDew-latest.txt on Android).
/// </summary>
public sealed class MiniDewSessionLogger : IDisposable
{
    public const string DefaultLogFileName = "MiniDew-latest.txt";
    public const string AndroidDefaultLogsPath = "/storage/emulated/0/DewM/Logs";

    private readonly StreamWriter _writer;
    private readonly StringBuilder _buffer = new();

    public string LogFilePath { get; }

    public MiniDewSessionLogger(string? logsDirectory = null)
    {
        var dir = !string.IsNullOrWhiteSpace(logsDirectory)
            ? Path.GetFullPath(logsDirectory)
            : (OperatingSystem.IsAndroid() ? AndroidDefaultLogsPath : Path.Combine(AppContext.BaseDirectory, "Logs"));

        Directory.CreateDirectory(dir);
        LogFilePath = Path.Combine(dir, DefaultLogFileName);
        _writer = new StreamWriter(LogFilePath, append: false, Encoding.UTF8) { AutoFlush = true };
    }

    public TextWriter Writer => _writer;

    public void WriteBanner(string modsDirectory, string? gameVersion = null)
    {
        var now = DateTime.Now.ToString("HH:mm:ss");
        WriteRaw($"[{now} INFO  MiniDew] MiniDew v{ModLoader.CurrentVersion} (Powered by MinimalModLoader by NomeDesu)");
        WriteRaw($"[{now} INFO  MiniDew] Mods go here: {modsDirectory}");
        if (!string.IsNullOrWhiteSpace(gameVersion))
            WriteRaw($"[{now} INFO  MiniDew] Target Stardew Valley: v{gameVersion}");
        WriteRaw($"[{now} INFO  MiniDew] Runtime: {System.Runtime.InteropServices.RuntimeInformation.FrameworkDescription} / {System.Runtime.InteropServices.RuntimeInformation.OSArchitecture}");
    }

    public void WriteLine(string level, string source, string message)
    {
        var now = DateTime.Now.ToString("HH:mm:ss");
        WriteRaw($"[{now} {level,-5} {source}] {message}");
    }

    public void WriteReportSummary(ModLoadReport report)
    {
        WriteLine("INFO", "MiniDew", $"Loaded {report.LoadedCodeMods.Count} C# mod(s) and {report.LoadedContentPacks.Count} content pack(s).");
        foreach (var mod in report.LoadedCodeMods)
            WriteLine("INFO", "MiniDew", $"   {mod.Name} {mod.Version} by {mod.Author} | {mod.UniqueID}");
        foreach (var pack in report.LoadedContentPacks)
            WriteLine("INFO", "MiniDew", $"   {pack.Name} {pack.Version} by {pack.Author} (for {pack.ContentPackFor?.UniqueID})");
        if (report.SkippedMods.Count > 0)
        {
            WriteLine("WARN", "MiniDew", $"Skipped {report.SkippedMods.Count} mod(s):");
            foreach (var skipped in report.SkippedMods)
                WriteLine("WARN", "MiniDew", $"   - {skipped.DisplayName}: {skipped.Reason}");
        }
    }

    public string ExportSessionManifestJson(string outputDir, ModLoadReport report, string modsDirectory)
    {
        Directory.CreateDirectory(outputDir);
        var path = Path.Combine(outputDir, "minidew-session.json");
        var payload = new
        {
            loader = "MiniDew",
            engine = "MinimalModLoader",
            developer = "NomeDesu",
            version = ModLoader.CurrentVersion.ToString(),
            timestampUtc = DateTime.UtcNow.ToString("O"),
            modsDirectory,
            loadedCodeMods = report.LoadedCodeMods.Select(m => new { m.UniqueID, m.Name, version = m.Version.ToString(), m.Author, m.EntryDll }),
            loadedContentPacks = report.LoadedContentPacks.Select(p => new { p.UniqueID, p.Name, version = p.Version.ToString(), contentPackFor = p.ContentPackFor?.UniqueID }),
            skippedMods = report.SkippedMods.Select(s => new { s.DisplayName, s.Reason })
        };
        var json = JsonSerializer.Serialize(payload, new JsonSerializerOptions { WriteIndented = true });
        File.WriteAllText(path, json, Encoding.UTF8);
        return path;
    }

    private void WriteRaw(string line)
    {
        _writer.WriteLine(line);
        _buffer.AppendLine(line);
    }

    public string GetAllText() => _buffer.ToString();

    public void Dispose()
    {
        _writer.Dispose();
    }
}
