@echo off
setlocal
rem Starts the minifier with the fastest startup option the installed Java supports.
set "JAR=%~dp0jscsssminifier-1.0.0.jar"
set "DIR=%LOCALAPPDATA%\jscsssminifier"
set "OPTS=--enable-native-access=ALL-UNNAMED"
set "JAVA=java"
set "JAVAW=javaw"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVAW=%JAVA_HOME%\bin\javaw.exe"

if not exist "%JAR%" set "MSG=Cannot find jscsssminifier-1.0.0.jar next to this file." & goto fail
if not exist "%DIR%" mkdir "%DIR%"

rem Find the Java version, for example 21.0.13.1 or 25
set "VER="
"%JAVA%" -version 2> "%DIR%\ver.txt"
for /f "tokens=3" %%v in ('findstr /i /c:" version " "%DIR%\ver.txt"') do if not defined VER set "VER=%%~v"
if not defined VER set "MSG=Java was not found. Install JDK 21 or newer." & goto fail
for /f "tokens=1 delims=.-+" %%m in ("%VER%") do set "MAJOR=%%m"
if %MAJOR% LSS 21 set "MSG=Java 21 or newer is required. Found Java %VER%." & goto fail

rem Caches belong to one Java version and one build of the jar
for %%f in ("%JAR%") do set "STAMP=%%~zf-%%~tf"
set "STAMP=%STAMP:/=%"
set "STAMP=%STAMP::=%"
set "STAMP=%STAMP: =%"
set "BASE=%DIR%\%VER%-%STAMP%"

if %MAJOR% GEQ 25 goto aot25
if %MAJOR% EQU 24 goto aot24
goto cds

:aot25
rem Java 25 and newer: one-step ahead-of-time cache
if exist "%BASE%.aot" start "" "%JAVAW%" -XX:AOTCache="%BASE%.aot" %OPTS% -cp "%JAR%" jscsssminifier.App & exit /b 0
start /wait "" "%JAVAW%" -XX:AOTCacheOutput="%BASE%.aot" %OPTS% -cp "%JAR%" jscsssminifier.App
exit /b 0

:aot24
rem Java 24: record a run, then create the cache from it
if exist "%BASE%.aot" start "" "%JAVAW%" -XX:AOTCache="%BASE%.aot" %OPTS% -cp "%JAR%" jscsssminifier.App & exit /b 0
start /wait "" "%JAVAW%" -XX:AOTMode=record -XX:AOTConfiguration="%BASE%.aotconf" %OPTS% -cp "%JAR%" jscsssminifier.App
"%JAVA%" -XX:AOTMode=create -XX:AOTConfiguration="%BASE%.aotconf" -XX:AOTCache="%BASE%.aot" -cp "%JAR%" jscsssminifier.App
exit /b 0

:cds
rem Java 21 to 23: class data sharing archive, rebuilt by Java when needed
start "" "%JAVAW%" -XX:+AutoCreateSharedArchive -XX:SharedArchiveFile="%BASE%.jsa" %OPTS% -jar "%JAR%"
exit /b 0

:fail
powershell -NoProfile -Command "Add-Type -AssemblyName PresentationFramework; [void][System.Windows.MessageBox]::Show('%MSG%','JS and CSS Minifier')"
exit /b 1
