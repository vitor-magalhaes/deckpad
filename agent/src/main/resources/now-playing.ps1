# DeckPad helper: prints the current Windows media session as JSON lines on stdout.
#   {"type":"state","active":true,"title":"...","artist":"...","album":"...","status":"Playing","position":12,"duration":200}
#   {"type":"cover","data":"<base64 jpeg, empty string to clear>"}
# Started by the agent while a tablet is connected. Exits when the agent process is gone.
param([int]$ParentPid = 0)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
Add-Type -AssemblyName System.Drawing

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]

function Await($operation, $resultType) {
    $task = $asTaskGeneric.MakeGenericMethod($resultType).Invoke($null, @($operation))
    $task.Wait(-1) | Out-Null
    $task.Result
}

$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime]
$propsType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties,Windows.Media.Control,ContentType=WindowsRuntime]
$streamType = [Windows.Storage.Streams.IRandomAccessStreamWithContentType,Windows.Storage.Streams,ContentType=WindowsRuntime]

# Non-ASCII characters are written as \uXXXX so the output does not depend on the console encoding.
function Emit($obj) {
    $json = $obj | ConvertTo-Json -Compress
    $json = [regex]::Replace($json, '[^\x00-\x7F]', { param($m) '\u{0:x4}' -f [int][char]$m.Value })
    [Console]::Out.WriteLine($json)
    [Console]::Out.Flush()
}

function Get-CoverBase64($props) {
    if (-not $props.Thumbnail) { return $null }
    $stream = Await ($props.Thumbnail.OpenReadAsync()) $streamType
    $asStreamForRead = [System.IO.WindowsRuntimeStreamExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsStreamForRead' -and $_.GetParameters().Count -eq 1
    } | Select-Object -First 1
    $netStream = $asStreamForRead.Invoke($null, @($stream))
    $mem = New-Object System.IO.MemoryStream
    $netStream.CopyTo($mem)
    $netStream.Dispose()
    $bytes = $mem.ToArray()

    # Shrink big covers to at most 300 px, to keep the download and the tablet memory small.
    try {
        $img = [System.Drawing.Image]::FromStream([System.IO.MemoryStream]::new($bytes))
        $max = 300
        if ($img.Width -gt $max -or $img.Height -gt $max) {
            $scale = [Math]::Min($max / $img.Width, $max / $img.Height)
            $w = [int]($img.Width * $scale)
            $h = [int]($img.Height * $scale)
            $bmp = New-Object System.Drawing.Bitmap -ArgumentList $w, $h
            $g = [System.Drawing.Graphics]::FromImage($bmp)
            $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $g.DrawImage($img, 0, 0, $w, $h)
            $g.Dispose()
            $out = New-Object System.IO.MemoryStream
            $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Jpeg)
            $bytes = $out.ToArray()
            $bmp.Dispose()
        }
        $img.Dispose()
    }
    catch { }

    return [Convert]::ToBase64String($bytes)
}

$manager = Await ($managerType::RequestAsync()) $managerType

$lastKey = $null
$lastStatus = $null
$lastDuration = -1
$lastPos = 0
$lastTime = [DateTime]::UtcNow
$inactiveSent = $false
$coverDone = $false
$coverTries = 0

while ($true) {
    if ($ParentPid -gt 0 -and -not (Get-Process -Id $ParentPid -ErrorAction SilentlyContinue)) { break }

    try {
        $session = $manager.GetCurrentSession()
        if (-not $session) {
            if (-not $inactiveSent) {
                Emit ([ordered]@{ type = 'state'; active = $false })
                $inactiveSent = $true
                $lastKey = $null
                $lastStatus = $null
                $coverDone = $false
            }
        }
        else {
            $inactiveSent = $false
            $props = Await ($session.TryGetMediaPropertiesAsync()) $propsType
            $title = [string]$props.Title
            $artist = [string]$props.Artist
            $album = [string]$props.AlbumTitle
            $playback = $session.GetPlaybackInfo()
            $timeline = $session.GetTimelineProperties()
            $status = $playback.PlaybackStatus.ToString()
            $duration = [int]$timeline.EndTime.TotalSeconds

            $pos = $timeline.Position.TotalSeconds
            if ($status -eq 'Playing') {
                $elapsed = ([DateTimeOffset]::UtcNow - $timeline.LastUpdatedTime).TotalSeconds
                if ($elapsed -gt 0 -and $elapsed -lt 7200) { $pos += $elapsed }
            }
            if ($duration -gt 0 -and $pos -gt $duration) { $pos = $duration }
            if ($pos -lt 0) { $pos = 0 }
            $pos = [int]$pos

            $key = "$($session.SourceAppUserModelId)|$title|$artist|$album"
            $expected = $lastPos
            if ($lastStatus -eq 'Playing') { $expected += ([DateTime]::UtcNow - $lastTime).TotalSeconds }

            $changed = ($key -ne $lastKey) -or ($status -ne $lastStatus) -or
                       ($duration -ne $lastDuration) -or ([Math]::Abs($pos - $expected) -gt 2)
            if ($changed) {
                Emit ([ordered]@{
                    type = 'state'; active = $true; title = $title; artist = $artist; album = $album
                    status = $status; position = $pos; duration = $duration
                })
                $lastPos = $pos
                $lastTime = [DateTime]::UtcNow
                $lastStatus = $status
                $lastDuration = $duration
            }

            if ($key -ne $lastKey) {
                if ($coverDone) { Emit ([ordered]@{ type = 'cover'; data = '' }) }
                $coverDone = $false
                $coverTries = 0
            }
            $lastKey = $key

            # Some players take a moment to provide the cover, so try a few times.
            if (-not $coverDone -and $coverTries -lt 5) {
                $coverTries++
                $b64 = $null
                try { $b64 = Get-CoverBase64 $props } catch { }
                if ($b64) {
                    Emit ([ordered]@{ type = 'cover'; data = $b64 })
                    $coverDone = $true
                }
            }
        }
    }
    catch { }

    Start-Sleep -Milliseconds 1000
}