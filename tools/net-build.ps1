$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
$lib=Join-Path $Build 'network'
$compiler=@('kotlin-compiler-embeddable','kotlin-stdlib','kotlin-reflect','kotlin-daemon-embeddable','kotlin-script-runtime','trove4j','kotlinx-coroutines-core-jvm','annotations') | ForEach-Object {"$lib\$_.jar"}
$deps=@('kotlin-stdlib','iroh','jna','kotlinx-coroutines-core-jvm') | ForEach-Object {"$lib\$_.jar"}
& "$env:JAVA_HOME\bin\java.exe" -cp ($compiler -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -jvm-target 1.8 -no-reflect -no-stdlib -classpath ($deps -join ';') -d "$lib\channel.jar" "$Root\network\Relay.kt"
if($LASTEXITCODE){throw 'channel compilation failed'}
$dir=Join-Path $Build 'peer21'
New-Item -ItemType Directory -Path "$dir\lib" -Force | Out-Null
foreach($file in @('kotlin-stdlib','kotlinx-coroutines-core-jvm','channel')){Copy-Item -LiteralPath "$lib\$file.jar" -Destination "$dir\lib" -Force}
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach($n in @("iroh","jna")){
    $src=[IO.Compression.ZipFile]::OpenRead("$lib\$n.jar")
    $dest=[System.IO.File]::Create("$dir\lib\$n.jar")
    $zip=New-Object System.IO.Compression.ZipArchive($dest,[IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach($item in $src.Entries) {
            if($item.FullName -match '\.class$|\.kotlin_module$|win32-x86-64/.*\.dll$|META-INF/(LICENSE|NOTICE|services/)' -and $item.FullName -notmatch 'META-INF/versions/.*/module-info'){
                $output=$zip.CreateEntry($item.FullName).Open()
                $input=$item.Open()
                try{$input.CopyTo($output)}finally{$input.Dispose();$output.Dispose()}
            }
        }
    } finally {$src.Dispose();$zip.Dispose();$dest.Dispose()}
}
if(!(Test-Path -LiteralPath "$dir\jre\bin\java.exe")){
    & "$env:JAVA_HOME\bin\jlink.exe" --add-modules java.base,java.logging,java.management,java.naming,jdk.unsupported,jdk.crypto.ec,jdk.crypto.mscapi --strip-debug --no-header-files --no-man-pages --compress=2 --output "$dir\jre"
    if($LASTEXITCODE){throw 'runtime creation failed'}
}
Get-ChildItem "$dir\lib" | Select-Object Name,Length
