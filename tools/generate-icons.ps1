# Generates icons for DeckPad buttons into %APPDATA%\DeckPad\icons\<button id>.png
# - launch buttons: icon of the shortcut (or the game's icon for Steam .url files)
# - open buttons: favicon of the website (via Google's favicon service)
# Existing files are kept, so you can put your own PNGs there. Use -Force to regenerate everything.
# Use -OutDir to write them somewhere else, for example to preview the result.
param([switch]$Force, [string]$OutDir)

Add-Type -AssemblyName System.Drawing
# Extracts icons at 256 px. ExtractAssociatedIcon only gives 32 px, with the shortcut arrow on top.
Add-Type -Namespace DeckPad -Name Native -MemberDefinition @'
[DllImport("user32.dll", CharSet = CharSet.Unicode)]
public static extern uint PrivateExtractIcons(string file, int index, int cx, int cy, IntPtr[] icons, uint[] ids, uint count, uint flags);
[DllImport("user32.dll")]
public static extern bool DestroyIcon(IntPtr icon);
'@

$dataDir = Join-Path $env:APPDATA "DeckPad"
$iconsDir = if ($OutDir) { $OutDir } else { Join-Path $dataDir "icons" }
New-Item -ItemType Directory -Force $iconsDir | Out-Null

$buttons = Get-Content (Join-Path $dataDir "buttons.json") -Raw -Encoding UTF8 | ConvertFrom-Json

# Sites used for non-https targets such as spotify: or discord://
$siteFor = @{
    "spotify:"  = "open.spotify.com"
    "discord://" = "discord.com"
    "steam://"  = "store.steampowered.com"
}

function Get-Domain([string]$target) {
    if ($target -like "https://*") { return ([uri]$target).Host }
    foreach ($key in $siteFor.Keys) {
        if ($target -like "$key*") { return $siteFor[$key] }
    }
    return $null
}

function Get-IconBitmap([string]$path) {
    if ([IO.Path]::GetExtension($path).ToLower() -eq ".url") {
        # Steam shortcuts point to the game's .ico file
        $line = Select-String -Path $path -Pattern '^IconFile=(.+)$' | Select-Object -First 1
        if (-not $line) { return $null }
        $ico = $line.Matches[0].Groups[1].Value.Trim()
        if (-not (Test-Path $ico)) { return $null }
        foreach ($size in 256, 64) {
            try {
                $icon = New-Object System.Drawing.Icon -ArgumentList $ico, $size, $size
                return $icon.ToBitmap()
            } catch { }
        }
        return $null
    }
    $source = $path
    $index = 0
    if ([IO.Path]::GetExtension($path).ToLower() -eq ".lnk") {
        # Use the icon chosen by the shortcut, or the icon of the program it opens.
        $link = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
        $source = $link.TargetPath
        if ($link.IconLocation -match '^(.+),\s*(-?\d+)$') {
            $file = [Environment]::ExpandEnvironmentVariables($Matches[1])
            if (Test-Path -LiteralPath $file) { $source = $file; $index = [int]$Matches[2] }
        }
    }
    $bmp = Get-LargeIcon $source $index
    if ($bmp) { return $bmp }
    $icon = [System.Drawing.Icon]::ExtractAssociatedIcon($path)
    if ($icon) { return $icon.ToBitmap() }
    return $null
}

function Get-LargeIcon([string]$file, [int]$index) {
    if (-not $file -or -not (Test-Path -LiteralPath $file)) { return $null }
    $handles = New-Object IntPtr[] 1
    $ids = New-Object uint32[] 1
    $count = [DeckPad.Native]::PrivateExtractIcons($file, $index, 256, 256, $handles, $ids, 1, 0)
    if ($count -ne 1 -or $handles[0] -eq [IntPtr]::Zero) { return $null }
    try { return [System.Drawing.Icon]::FromHandle($handles[0]).ToBitmap() }
    finally { [DeckPad.Native]::DestroyIcon($handles[0]) | Out-Null }
}

function Save-Png($bitmap, [string]$out) {
    $size = 128
    $canvas = New-Object System.Drawing.Bitmap -ArgumentList $size, $size
    $g = [System.Drawing.Graphics]::FromImage($canvas)
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.DrawImage($bitmap, 0, 0, $size, $size)
    $g.Dispose()
    $canvas.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $canvas.Dispose()
}

# Tries a few places and keeps the biggest image, because many favicons are only 32 px.
function Save-SiteIcon([string]$domain, [string]$out) {
    $urls = "https://www.google.com/s2/favicons?domain=$domain&sz=128",
            "https://t1.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=https://$domain&size=128",
            "https://$domain/apple-touch-icon.png"
    $best = 0
    foreach ($url in $urls) {
        if ($best -ge 100) { break }
        try {
            $bytes = (Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 15).Content
            $image = [System.Drawing.Image]::FromStream([IO.MemoryStream]::new([byte[]]$bytes))
            if ($image.Width -gt $best) {
                $image.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
                $best = $image.Width
            }
            $image.Dispose()
        } catch { }
    }
    if ($best -eq 0) { throw "no icon found for $domain" }
}

foreach ($b in $buttons) {
    $out = Join-Path $iconsDir ($b.id + ".png")
    if ($b.action -eq "media") { continue }
    if ((Test-Path $out) -and -not $Force) { Write-Host "KEEP $($b.label)"; continue }

    try {
        if ($b.action -eq "launch") {
            $target = $b.target -replace '/', '\'
            $bmp = $null
            if (Test-Path $target) { $bmp = Get-IconBitmap $target }
            if ($bmp) { Save-Png $bmp $out; Write-Host "OK   $($b.label)" }
            else { Write-Host "SKIP $($b.label) (no icon found, add $($b.id).png by hand)" }
        }
        elseif ($b.action -eq "open") {
            $domain = Get-Domain $b.target
            if ($domain) {
                Save-SiteIcon $domain $out
                Write-Host "OK   $($b.label)"
            }
            else { Write-Host "SKIP $($b.label) (add $($b.id).png by hand)" }
        }
    }
    catch {
        Write-Host "FAIL $($b.label): $($_.Exception.Message)"
    }
}

Write-Host "Done. Icons are in $iconsDir"