param(
    [string]$OutputDirectory = '',
    [string]$Architectures = 'arm64-v8a,x86_64',
    [switch]$Offline
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
if (!$OutputDirectory) { $OutputDirectory = Join-Path $projectRoot 'android/core-jni/build/generated/rustJniLibs' }
$ndkCandidates = @($env:ANDROID_NDK_HOME, (Join-Path $projectRoot '.tools/android-ndk-r27d'))
if ($env:LOCALAPPDATA) {
    $installed = Join-Path $env:LOCALAPPDATA 'Android/Sdk/ndk'
    if (Test-Path -LiteralPath $installed) { $ndkCandidates += Get-ChildItem -LiteralPath $installed -Directory | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName }
}
$ndkPath = $ndkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe')) } | Select-Object -First 1
if (!$ndkPath) { throw 'Install Android NDK r27d in the Android SDK or set ANDROID_NDK_HOME. Rust is required; no Kotlin-only APK will be built.' }
$cargoExe = Join-Path $env:USERPROFILE '.cargo/bin/cargo.exe'
# MinGW build-script linkers cannot reliably write into non-ASCII workspace paths.
$env:CARGO_TARGET_DIR = Join-Path $env:USERPROFILE '.cargo_target/powerbeats-android'
$toolchainBin = Join-Path $ndkPath 'toolchains/llvm/prebuilt/windows-x86_64/bin'
$targets = @{ 'arm64-v8a' = @('aarch64-linux-android', 'aarch64-linux-android26-clang.cmd'); 'x86_64' = @('x86_64-linux-android', 'x86_64-linux-android26-clang.cmd') }
Push-Location $projectRoot
try {
    foreach ($abi in $Architectures.Split(',')) {
        if (!$targets.ContainsKey($abi)) { throw "Unsupported Android ABI: $abi" }
        $target, $linker = $targets[$abi]
        $linkerVariable = 'CARGO_TARGET_' + $target.Replace('-','_').ToUpperInvariant() + '_LINKER'
        [Environment]::SetEnvironmentVariable($linkerVariable, (Join-Path $toolchainBin $linker), 'Process')
        $flagsVariable = 'CARGO_TARGET_' + $target.Replace('-','_').ToUpperInvariant() + '_RUSTFLAGS'
        [Environment]::SetEnvironmentVariable($flagsVariable,
            '-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384', 'Process')
        $cargoArguments = @('build','--locked','--release','--package','powerbeats-ffi','--target',$target)
        if ($Offline) { $cargoArguments += '--offline' }
        & $cargoExe @cargoArguments
        if ($LASTEXITCODE -ne 0) { throw "Rust build failed for $abi" }
        $library = Join-Path $env:CARGO_TARGET_DIR "$target/release/libpowerbeats_ffi.so"
        if (!(Test-Path -LiteralPath $library)) { throw "Missing Rust output: $library" }
        $destination = Join-Path $OutputDirectory $abi
        New-Item -ItemType Directory -Force -Path $destination | Out-Null
        Copy-Item -LiteralPath $library -Destination (Join-Path $destination 'libpowerbeats_ffi.so') -Force
    }
} finally { Pop-Location }
