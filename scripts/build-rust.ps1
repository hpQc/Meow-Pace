# 交叉编译 Rust 核心为 arm64-v8a 的 libinterstellar.so，复制到 app/src/main/jniLibs/arm64-v8a。
# 工具链（全部装于 D:\AIWork\toolchain）：JDK17、Android SDK(build-tools 35)、NDK r27、Rust(GNU host)。
# 用法： pwsh scripts/build-rust.ps1           # release
#        pwsh scripts/build-rust.ps1 -Debug    # debug
param([switch]$Debug)
$ErrorActionPreference = "Stop"

$root    = Split-Path -Parent $PSScriptRoot
$rustDir = Join-Path $root "rust"
$dst     = Join-Path $root "app\src\main\jniLibs\arm64-v8a"
New-Item -ItemType Directory -Force -Path $dst | Out-Null

$cargoHome  = 'D:\AIWork\toolchain\rust\cargo'
$rustupHome = 'D:\AIWork\toolchain\rust\rustup'
$ndkBin     = 'D:\AIWork\toolchain\ndk\android-ndk-r27\toolchains\llvm\prebuilt\windows-x86_64\bin'
$mingwBin   = 'D:\AIWork\toolchain\mingw\mingw64\bin'

$env:RUSTUP_HOME = $rustupHome
$env:CARGO_HOME  = $cargoHome
$env:TMP = 'D:\AIWork\toolchain\tmp'
$env:TEMP = $env:TMP
New-Item -ItemType Directory -Force -Path $env:TMP | Out-Null
$env:PATH = "$cargoHome\bin;$ndkBin;$mingwBin;$env:PATH"
$env:CC_aarch64_linux_android     = "$ndkBin\clang.exe"
$env:CFLAGS_aarch64_linux_android = "--target=aarch64-linux-android26"
$env:AR_aarch64_linux_android     = "$ndkBin\llvm-ar.exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = "$ndkBin\clang.exe"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_AR     = "$ndkBin\llvm-ar.exe"

Push-Location $rustDir
try {
    if ($Debug) {
        & "$cargoHome\bin\cargo.exe" build --target aarch64-linux-android
    } else {
        & "$cargoHome\bin\cargo.exe" build --release --target aarch64-linux-android
    }
    if ($LASTEXITCODE -ne 0) { throw "cargo build failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
}

$so = if ($Debug) { Join-Path $rustDir "target\aarch64-linux-android\debug\libinterstellar.so" }
      else         { Join-Path $rustDir "target\aarch64-linux-android\release\libinterstellar.so" }
Copy-Item $so (Join-Path $dst "libinterstellar.so") -Force
Write-Output ("OK -> " + (Join-Path $dst "libinterstellar.so"))
