@rem Gradle startup script for Windows
@if "%DEBUG%"=="" @echo off
@rem ##########################################################################
@rem
@rem  Gradle startup script for Windows. Runs GradleWrapperMain using the pinned
@rem  Gradle 8.9 distribution from gradle/wrapper/gradle-wrapper.properties.
@rem
@rem ##########################################################################
setlocal

set DIRNAME=%~dp0
if "%DIRNAME%"=="" set DIRNAME=.
set APP_BASE_NAME=%~n0
set APP_HOME=%DIRNAME%

if not exist "%APP_HOME%\gradle\wrapper\gradle-wrapper.jar" (
  echo ERROR: Gradle wrapper JAR is missing: "%APP_HOME%\gradle\wrapper\gradle-wrapper.jar" 1>&2
  echo Run the bootstrap script to download it: 1>&2
  echo   "%APP_HOME%\scripts\bootstrap-gradle-wrapper.sh" 1>&2
  exit /b 1
)

set DEFAULT_JVM_OPTS="-Dorg.gradle.appname=gradlew"
set CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar

@rem Find java.exe.
if defined JAVA_HOME goto findJavaFromJavaHome
set JAVA_EXE=java.exe
%JAVA_EXE% -version >NUL 2>&1
if %ERRORLEVEL% equ 0 goto execute
echo ERROR: JAVA_HOME is not set and no 'java' command could be found in PATH. 1>&2
echo Set JAVA_HOME to a JDK 17 installation and try again. 1>&2
exit /b 1

:findJavaFromJavaHome
set JAVA_HOME=%JAVA_HOME:"=%
set JAVA_EXE=%JAVA_HOME%/bin/java.exe
if exist "%JAVA_EXE%" goto execute
echo ERROR: JAVA_HOME is set to an invalid directory: %JAVA_HOME% 1>&2
exit /b 1

:execute
"%JAVA_EXE%" %DEFAULT_JVM_OPTS% %JAVA_OPTS% %GRADLE_OPTS% -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*
