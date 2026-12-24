# Generates icons for DeckPad buttons into %APPDATA%\DeckPad\icons\<button id>.png
# - launch buttons: icon of the shortcut (or the game's icon for Steam .url files)
# - open buttons: favicon of the website (via Google's favicon service)
# Existing files are kept, so you can put your own PNGs there. Use -Force to regenerate everything.
param([switch]$Force)

Add-Type -AssemblyName System.Drawing

$dataDir = Join-Path $env:APPDATA "DeckPad"
$iconsDir = Join-Path $dataDir "icons"
New-Item -ItemType Directory -Force $iconsDir | Out-Null

$buttons = Get-Content (Join-Path $dataDir "buttons.json") -Raw -Encoding UTF8 | ConvertFrom-Json

# Sites used for non-https targets such as spotify: or discord://
$siteFor = @{
    "spotify:"  = "spotify.com"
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
    $icon = [System.Drawing.Icon]::ExtractAssociatedIcon($path)
    if ($icon) { return $icon.ToBitmap() }
    return $null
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
                $url = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
                Invoke-WebRequest -Uri $url -OutFile $out -UseBasicParsing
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