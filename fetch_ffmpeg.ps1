param(
    [string]$Dest = (Join-Path $PSScriptRoot "dist"),
    [switch]$Force
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$names = @("ffmpeg.exe", "ffprobe.exe")
if (-not $Force) {
    $missing = @($names | Where-Object { -not (Test-Path -LiteralPath (Join-Path $Dest $_)) })
    if ($missing.Count -eq 0) {
        Write-Host "Already present: $Dest\ffmpeg.exe and $Dest\ffprobe.exe (use -Force to re-download)"
        exit 0
    }
}

$url = "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip"
$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("ffmpeg_essentials_" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
    $zip = Join-Path $tmp "ffmpeg.zip"
    Write-Host "Downloading $url ..."
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    $extract = Join-Path $tmp "extracted"
    Expand-Archive -LiteralPath $zip -DestinationPath $extract
    New-Item -ItemType Directory -Force -Path $Dest | Out-Null
    foreach ($name in $names) {
        $src = Get-ChildItem -LiteralPath $extract -Recurse -Filter $name -File | Select-Object -First 1
        if (-not $src) { throw "Not found in archive: $name" }
        Copy-Item -LiteralPath $src.FullName -Destination (Join-Path $Dest $name) -Force
        Write-Host "Copied: $Dest\$name"
    }
} finally {
    Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "Done. You can now run PyInstaller."