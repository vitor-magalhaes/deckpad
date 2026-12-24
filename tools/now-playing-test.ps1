# Prototype: reads the current Windows media session (Spotify, browser, ...).
# Run with Windows PowerShell 5.1:
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\now-playing-test.ps1

Add-Type -AssemblyName System.Runtime.WindowsRuntime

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

$manager = Await ($managerType::RequestAsync()) $managerType
$session = $manager.GetCurrentSession()
if (-not $session) {
    Write-Host "No media session found. Start playing something in Spotify and try again."
    exit
}

$props = Await ($session.TryGetMediaPropertiesAsync()) $propsType
$playback = $session.GetPlaybackInfo()
$timeline = $session.GetTimelineProperties()

$info = [ordered]@{
    app      = $session.SourceAppUserModelId
    title    = $props.Title
    artist   = $props.Artist
    album    = $props.AlbumTitle
    status   = $playback.PlaybackStatus.ToString()
    position = [int]$timeline.Position.TotalSeconds
    duration = [int]$timeline.EndTime.TotalSeconds
}
$info | ConvertTo-Json -Compress

# Cover art
$out = Join-Path $env:TEMP "deckpad-cover.jpg"
try {
    if (-not $props.Thumbnail) {
        Write-Host "This player did not provide cover art."
        exit
    }
    $stream = Await ($props.Thumbnail.OpenReadAsync()) $streamType
    $bytes = $null

    # Method 1: convert to a .NET stream by reflection
    try {
        $asStreamForRead = [System.IO.WindowsRuntimeStreamExtensions].GetMethods() | Where-Object {
            $_.Name -eq 'AsStreamForRead' -and $_.GetParameters().Count -eq 1
        } | Select-Object -First 1
        $netStream = $asStreamForRead.Invoke($null, @($stream))
        $mem = New-Object System.IO.MemoryStream
        $netStream.CopyTo($mem)
        $bytes = $mem.ToArray()
        Write-Host "(read with method 1)"
    }
    catch {
        Write-Host "Method 1 failed: $($_.Exception.Message)"
    }

    # Method 2: read with a WinRT DataReader
    if (-not $bytes) {
        $readerType = [Windows.Storage.Streams.DataReader,Windows.Storage.Streams,ContentType=WindowsRuntime]
        $reader = $readerType::new($stream)
        $size = [uint32]$stream.Size
        Await ($reader.LoadAsync($size)) ([uint32]) | Out-Null
        $bytes = New-Object byte[] $size
        $reader.ReadBytes($bytes)
        Write-Host "(read with method 2)"
    }

    [System.IO.File]::WriteAllBytes($out, $bytes)
    Write-Host "Cover saved: $out ($($bytes.Length) bytes)"
    Start-Process $out
}
catch {
    Write-Host "Cover failed: $($_.Exception.Message)"
}