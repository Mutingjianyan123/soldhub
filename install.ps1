param([string]$InstallDirectory = (Join-Path $env:LOCALAPPDATA 'Jianlian\versions'))

$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
$headers = @{ Accept = 'application/vnd.github+json'; 'User-Agent' = 'Jianlian-Installer' }
$release = Invoke-RestMethod -Uri 'https://api.github.com/repos/Mutingjianyan123/soldhub/releases/latest' -Headers $headers
$asset = @($release.assets | Where-Object { $_.name -match '^Jianlian-Windows-[0-9][0-9A-Za-z.\-]*\.zip$' })
$checksums = @($release.assets | Where-Object { $_.name -eq 'SHA256.txt' })
if ($asset.Count -ne 1 -or $checksums.Count -ne 1) { throw 'The release is missing the Windows archive or SHA256.txt.' }

$temporaryRoot = Join-Path $env:TEMP ('jianlian-install-' + [Guid]::NewGuid().ToString('N'))
$archive = Join-Path $temporaryRoot $asset[0].name
New-Item -ItemType Directory -Path $temporaryRoot | Out-Null
try {
    Invoke-WebRequest -UseBasicParsing -Uri $asset[0].browser_download_url -OutFile $archive
    $checksumFile = Join-Path $temporaryRoot 'SHA256.txt'
    Invoke-WebRequest -UseBasicParsing -Uri $checksums[0].browser_download_url -OutFile $checksumFile
    $expected = $null
    foreach ($line in Get-Content -LiteralPath $checksumFile) {
        if ($line -match '^([0-9A-Fa-f]{64})\s+\*?(.+)$' -and $Matches[2] -eq $asset[0].name) { $expected = $Matches[1] }
    }
    if (!$expected -or (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $expected) { throw 'The Windows archive checksum did not match.' }
    Expand-Archive -LiteralPath $archive -DestinationPath $temporaryRoot
    $source = Join-Path $temporaryRoot 'Jianlian'
    if (!(Test-Path -LiteralPath (Join-Path $source 'install.ps1') -PathType Leaf)) { throw 'The release archive does not contain Jianlian\install.ps1.' }
    # Keep each installed release available for the marketplace and its absolute MCP command.
    $version = [IO.Path]::GetFileNameWithoutExtension($asset[0].name)
    $destination = Join-Path $InstallDirectory ($version + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    Get-ChildItem -LiteralPath $source -Force | Copy-Item -Destination $destination -Recurse -Force
    & (Join-Path $destination 'install.ps1')
    Write-Output ('Installation files saved to ' + $destination)
}
finally {
    $resolvedTemporaryRoot = [IO.Path]::GetFullPath($temporaryRoot)
    $temporaryPrefix = [IO.Path]::GetFullPath($env:TEMP).TrimEnd('\') + '\jianlian-install-'
    if ($resolvedTemporaryRoot.StartsWith($temporaryPrefix, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedTemporaryRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
}
