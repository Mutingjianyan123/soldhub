$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
$avd=Join-Path $env:ANDROID_AVD_HOME 'link.avd'
New-Item $avd -ItemType Directory -Force | Out-Null
New-Item -ItemType Directory -Path "$env:ANDROID_HOME\platforms" -Force | Out-Null
[IO.File]::WriteAllText("$env:ANDROID_AVD_HOME\link.ini","avd.ini.encoding=UTF-8\npath=$avd\npath.rel=avd\link.avd\ntarget=android-35\n".Replace('\n',[Environment]::NewLine))
@"
AvdId=link
avd.ini.displayname=Jianlian Test
PlayStore.enabled=false
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.keyboard=yes
hw.ramSize=3072
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
hw.lcd.width=1080
hw.lcd.height=2340
hw.lcd.density=420
hw.camera.front=none
hw.camera.back=emulated
hw.audioInput=no
hw.audioOutput=no
hw.gps=no
hw.sdCard=no
disk.dataPartition.size=3500M
image.sysdir.1=system-images\android-35\default\x86_64\
tag.id=default
tag.display=Default
skin.dynamic=yes
showDeviceFrame=no
fastboot.forceColdBoot=yes
"@ | Set-Content -Encoding ascii -LiteralPath "$avd\config.ini"
& $Adb -P 5147 start-server
$arguments=@('-avd','link','-port','5592','-no-window','-no-snapshot','-no-audio','-no-boot-anim','-gpu','swiftshader_indirect','-no-metrics')
$p=Start-Process -FilePath $Emu -ArgumentList $arguments -PassThru -WindowStyle Hidden -RedirectStandardOutput "$Build\emu-out.log" -RedirectStandardError "$Build\emu-err.log" -WorkingDirectory $Build
Write-Output ("Emulator "+$p.Id)
for ($i=0;$i -lt 120;$i++) {
    Start-Sleep -Seconds 2
    if ($p.HasExited) {Get-Content "$Build\emu-err.log" -Tail 20; Get-Content "$Build\emu-out.log" -Tail 20; throw "Emulator stopped $($p.ExitCode)"}
    $list=& $Adb -P 5147 devices
    if (($list -match 'emulator-5592\s+device') -and ((& $Adb -P 5147 -s $Device shell getprop sys.boot_completed) -eq '1')) {
        & $Adb -P 5147 -s $Device shell input keyevent 82
        & $Adb -P 5147 -s $Device shell getprop ro.build.version.release
        Write-Output 'Android ready'
        return
    }
}
throw 'Boot timeout'
