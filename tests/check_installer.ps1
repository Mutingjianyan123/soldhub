$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$projectRoot = Split-Path $PSScriptRoot -Parent
$testRoot = Join-Path ([IO.Path]::GetTempPath()) ('jianlian-installer-test-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path "$testRoot\fixture\Jianlian\.agents\plugins" -Force | Out-Null
try {
    [IO.File]::WriteAllText("$testRoot\fixture\Jianlian\install.ps1", '[IO.File]::WriteAllText((Join-Path $PSScriptRoot ''installed.txt''), ''OK'')')
    [IO.File]::WriteAllText("$testRoot\fixture\Jianlian\.agents\plugins\marketplace.json", '{}')
    $script:fixtureZip = Join-Path $testRoot 'fixture.zip'
    [IO.Compression.ZipFile]::CreateFromDirectory("$testRoot\fixture", $script:fixtureZip)
    $script:fixtureHash = (Get-FileHash -LiteralPath $script:fixtureZip -Algorithm SHA256).Hash
    $script:badChecksum = $false
    function Invoke-RestMethod {
        param($Uri, $Headers)
        return @{ assets = @(
            @{ name = 'Jianlian-Windows-1.0.0.zip'; browser_download_url = 'https://example.invalid/package' },
            @{ name = 'SHA256.txt'; browser_download_url = 'https://example.invalid/checksum' }
        ) }
    }
    function Invoke-WebRequest {
        param([switch]$UseBasicParsing, $Uri, $OutFile)
        if ($Uri -eq 'https://example.invalid/package') { Copy-Item -LiteralPath $fixtureZip -Destination $OutFile }
        elseif ($Uri -eq 'https://example.invalid/checksum') {
            $hash = if ($badChecksum) { '0' * 64 } else { $fixtureHash }
            [IO.File]::WriteAllText($OutFile, "$hash  Jianlian-Windows-1.0.0.zip")
        }
        else { throw 'Unexpected download URL.' }
    }
    $versions = Join-Path $testRoot 'versions'
    & "$projectRoot\install.ps1" -InstallDirectory $versions
    $installed = @(Get-ChildItem -LiteralPath $versions -Filter installed.txt -Recurse)
    if ($installed.Count -ne 1 -or (Get-Content -LiteralPath $installed[0].FullName) -ne 'OK') { throw 'The installed files were not preserved.' }
    if (!(Test-Path -LiteralPath (Join-Path $installed[0].DirectoryName '.agents\plugins\marketplace.json'))) { throw 'The hidden marketplace directory was not copied.' }
    $script:badChecksum = $true
    $rejected = $false
    try { & "$projectRoot\install.ps1" -InstallDirectory (Join-Path $testRoot 'invalid') }
    catch { if ($_.Exception.Message -match 'checksum did not match') { $rejected = $true } else { throw } }
    if (!$rejected -or (Test-Path -LiteralPath (Join-Path $testRoot 'invalid'))) { throw 'Invalid download checksum was not blocked.' }
    Write-Output 'PASS persistent installation, hidden marketplace files and rejected checksum mismatch'
}
finally {
    $resolvedTestRoot = [IO.Path]::GetFullPath($testRoot)
    $testPrefix = [IO.Path]::GetTempPath().TrimEnd('\') + '\jianlian-installer-test-'
    if ($resolvedTestRoot.StartsWith($testPrefix, [StringComparison]::OrdinalIgnoreCase)) { Remove-Item -LiteralPath $resolvedTestRoot -Recurse -Force }
}
