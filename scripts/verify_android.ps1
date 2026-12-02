param(
    [switch]$DeviceTests,
    [string]$DeviceSerial,
    [ValidateSet('Workflow','Advanced','Native4K','Gesture','AdvancedUI','FlowQuality','CachePerformance','RustCache')]
    [string]$DeviceSuite = 'Workflow'
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$androidRoot = Join-Path $projectRoot 'android'
$cacheRoot = Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1'
$gradle = Get-ChildItem (Join-Path $env:USERPROFILE '.gradle/wrapper/dists/gradle-8.7-bin') -Filter gradle.bat -Recurse | Select-Object -First 1 -ExpandProperty FullName
if (!$gradle) { throw 'Open the android project in Android Studio and download Gradle 8.7 first.' }
$configuredJava = Join-Path $androidRoot '.gradle/config.properties'
if (Test-Path $configuredJava) {
    $javaLine = Get-Content $configuredJava | Where-Object { $_ -match '^java.home=' } | Select-Object -First 1
    if ($javaLine) { $env:JAVA_HOME = $javaLine.Substring(10).Replace('\:', ':').Replace('\\', '\') }
}
if (!(Test-Path (Join-Path $env:JAVA_HOME 'bin/java.exe'))) { throw 'Configure a JDK 17 or 21 in Android Studio first.' }
if ($DeviceTests -and !$DeviceSerial) { throw 'Provide -DeviceSerial for the intended emulator or device.' }
$tasks = @(':core-jni:compileDebugUnitTestKotlin', ':core-media:compileDebugUnitTestKotlin', ':feature-editor:compileDebugUnitTestKotlin', ':app:assembleDebug')
if ($DeviceTests) { $tasks += ':app:assembleDebugAndroidTest' }
Push-Location $androidRoot
try {
    & $gradle @tasks --offline --console=plain --max-workers=1 --no-daemon '-Dorg.gradle.jvmargs=-Xmx1536m -XX:+UseParallelGC -Dfile.encoding=UTF-8'
    if ($LASTEXITCODE -ne 0) { throw 'Android compilation failed.' }
} finally { Pop-Location }

# Direct classpath arguments avoid the Gradle 8.7 test-worker argument-file failure on
# Windows when the checkout path contains Cyrillic characters.
$jars = @('junit/junit/4.13.2', 'org.hamcrest/hamcrest-core/1.3', 'org.jetbrains.kotlin/kotlin-stdlib/2.0.0',
    'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.1', 'com.google.code.gson/gson/2.11.0') | ForEach-Object {
    $jar = Get-ChildItem (Join-Path $cacheRoot $_) -Filter '*.jar' -Recurse |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1 -ExpandProperty FullName
    if (!$jar) { throw "Missing cached test dependency: $_" }
    $jar
}
$classpath = (@(
    (Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debugUnitTest'),
    (Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debug')
) + $jars) -join ';'
[System.IO.Directory]::SetCurrentDirectory((Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debugUnitTest'))
Push-Location (Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debugUnitTest')
try {
    & (Join-Path $env:JAVA_HOME 'bin/java.exe') -cp $classpath org.junit.runner.JUnitCore com.powerbeats.core.jni.EditingWorkflowTest com.powerbeats.core.jni.TimelineSnappingTest com.powerbeats.core.jni.TimelineViewportTest com.powerbeats.core.jni.TimelineRowsTest com.powerbeats.core.jni.AudioGainEnvelopeTest com.powerbeats.core.jni.WaveformPeaksTest com.powerbeats.core.jni.AutoCaptionsTest
    if ($LASTEXITCODE -ne 0) { throw 'Editing regression tests failed.' }
} finally { Pop-Location }

Push-Location (Join-Path $androidRoot 'feature-editor/build/tmp/kotlin-classes/debugUnitTest')
try {
    $studioClasspath = (@(
        (Join-Path $androidRoot 'feature-editor/build/tmp/kotlin-classes/debugUnitTest'),
        (Join-Path $androidRoot 'feature-editor/build/tmp/kotlin-classes/debug'),
        (Join-Path $androidRoot 'core-media/build/tmp/kotlin-classes/debug'),
        (Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debug'),
        (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platforms/android-35/android.jar')) + $jars) -join ';'
    [System.IO.Directory]::SetCurrentDirectory((Join-Path $androidRoot 'feature-editor/build/tmp/kotlin-classes/debugUnitTest'))
    & (Join-Path $env:JAVA_HOME 'bin/java.exe') -cp $studioClasspath org.junit.runner.JUnitCore com.powerbeats.feature.editor.StudioMotionAnalysisTest
    if ($LASTEXITCODE -ne 0) { throw 'AI Studio motion checks failed.' }
} finally { Pop-Location }

# Run the real Media3 processor/pipeline on the JVM; no device or mocked audio implementation.
$mediaTestRuntime=Join-Path $projectRoot '.codex-inspection/test-runtime'
New-Item -ItemType Directory -Path $mediaTestRuntime -Force | Out-Null
$mediaCommonAar=Get-ChildItem (Join-Path $cacheRoot 'androidx.media3/media3-common/1.4.0') -Filter '*.aar' -Recurse | Select-Object -First 1 -ExpandProperty FullName
$mediaCommonJar=Join-Path $mediaTestRuntime 'media3-common-1.4.0.jar'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mediaArchive=[System.IO.Compression.ZipFile]::OpenRead($mediaCommonAar)
try {
    $mediaInput=$mediaArchive.GetEntry('classes.jar').Open()
    try {$mediaOutput=[System.IO.File]::Create($mediaCommonJar);try {$mediaInput.CopyTo($mediaOutput)}finally {$mediaOutput.Dispose()}}finally {$mediaInput.Dispose()}
} finally {$mediaArchive.Dispose()}
$mediaGuava=Get-ChildItem (Join-Path $cacheRoot 'com.google.guava/guava/33.0.0-android') -Filter '*.jar' -Recurse | Where-Object {$_.Name -notmatch 'sources|javadoc'} | Select-Object -First 1 -ExpandProperty FullName
$mediaProcessorClasspath=(@(
    (Join-Path $androidRoot 'core-media/build/tmp/kotlin-classes/debugUnitTest'),
    (Join-Path $androidRoot 'core-media/build/tmp/kotlin-classes/debug'),
    (Join-Path $androidRoot 'core-jni/build/tmp/kotlin-classes/debug'),
    (Join-Path $env:LOCALAPPDATA 'Android/Sdk/platforms/android-35/android.jar'),
    $mediaCommonJar,$mediaGuava)+$jars)-join ';'
& (Join-Path $env:JAVA_HOME 'bin/java.exe') -cp $mediaProcessorClasspath org.junit.runner.JUnitCore com.powerbeats.core.media.StudioAudioProcessorTest com.powerbeats.core.media.AudioInputTimestampsTest
if($LASTEXITCODE -ne 0){throw 'Media3 audio processor checks failed.'}

if ($DeviceTests) {
    $adb = Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'
    & $adb -s $DeviceSerial install -r (Join-Path $androidRoot 'app/build/outputs/apk/debug/app-debug.apk')
    if ($LASTEXITCODE -ne 0) { throw 'App installation failed.' }
    & $adb -s $DeviceSerial install -r (Join-Path $androidRoot 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')
    if ($LASTEXITCODE -ne 0) { throw 'Test installation failed.' }
    $runnerArgs = @('-w')
    $expected = 'PASS: real metadata'
    if ($DeviceSuite -eq 'Advanced') { $runnerArgs += @('-e','advancedOnly','true'); $expected = 'PASS: advanced editing' }
    if ($DeviceSuite -eq 'Native4K') { $runnerArgs += @('-e','nativeFourKOnly','true'); $expected = 'PASS: original 4K source' }
    if ($DeviceSuite -eq 'Gesture') { $runnerArgs += @('-e','gestureOnly','true'); $expected = 'PASS: editor touch gesture' }
    if ($DeviceSuite -eq 'AdvancedUI') { $runnerArgs += @('-e','advancedUiOnly','true'); $expected = 'PASS: advanced editing UI' }
    if ($DeviceSuite -eq 'FlowQuality') { $runnerArgs += @('-e','flowQualityOnly','true'); $expected = 'PASS: GPU motion quality' }
    if ($DeviceSuite -eq 'RustCache') { $runnerArgs += @('-e','rustCacheOnly','true'); $expected = 'PASS: packaged Rust, GPU textures and selective cache reuse' }
    if ($DeviceSuite -eq 'CachePerformance') { $runnerArgs += @('-e','cacheBenchmarkOnly','true'); $expected = 'PASS: cache decoder performance' }
    $result = & $adb -s $DeviceSerial shell am instrument @runnerArgs com.powerbeats.app.test/com.powerbeats.app.WorkflowInstrumentation
    $result
    if ($LASTEXITCODE -ne 0 -or ($result -join "`n") -notmatch [regex]::Escape($expected)) { throw 'Device integration checks failed.' }
}
