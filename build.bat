@echo off
chcp 65001 >nul
REM ============================================================
REM  NDBS Arena (Java) - BUILD
REM  Kompilasi semua source ke folder build\ .
REM  Butuh JDK 17+ (javac) di PATH.
REM ============================================================
cd /d "%~dp0"

set JDBC=lib\sqlite-jdbc-3.36.0.3.jar

if not exist "%JDBC%" (
    echo [ERROR] File "%JDBC%" tidak ditemukan.
    echo         Letakkan sqlite-jdbc-3.36.0.3.jar di folder lib\.
    pause >nul
    exit /b 1
)

if not exist build mkdir build

echo [BUILD] Kompilasi source...
javac -encoding UTF-8 -cp "%JDBC%" -d build ^
    src\ndbs\shared\*.java ^
    src\ndbs\database\*.java ^
    src\ndbs\server\game\*.java ^
    src\ndbs\server\matchmaking\*.java ^
    src\ndbs\client\*.java ^
    src\ndbs\tools\*.java

if errorlevel 1 (
    echo.
    echo [GAGAL] Kompilasi gagal. Periksa pesan error di atas.
    pause >nul
    exit /b 1
)

echo [OK] Build selesai. Class ada di folder build\.
pause >nul
