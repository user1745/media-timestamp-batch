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
        Write-Host "已存在: $Dest\ffmpeg.exe 和 $Dest\ffprobe.exe（如需重新下载请加 -Force）"
        exit 0
    }
}

$url = "https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip"
$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("ffmpeg_essentials_" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
    $zip = Join-Path $tmp "ffmpeg.zip"
    Write-Host "正在下载 $url ..."
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    $extract = Join-Path $tmp "extracted"
    Expand-Archive -LiteralPath $zip -DestinationPath $extract
    New-Item -ItemType Directory -Force -Path $Dest | Out-Null
    foreach ($name in $names) {
        $src = Get-ChildItem -LiteralPath $extract -Recurse -Filter $name -File | Select-Object -First 1
        if (-not $src) { throw "压缩包中未找到 $name" }
        Copy-Item -LiteralPath $src.FullName -Destination (Join-Path $Dest $name) -Force
        Write-Host "已复制: $Dest\$name"
    }
} finally {
    Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "完成。现在可以运行 PyInstaller 打包。"