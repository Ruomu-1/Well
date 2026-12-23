@echo off
rem ==== Well 服务器 · Windows 启动脚本 ====
rem 本文件是 GBK（中文 Windows 的原生代码页）编码，别另存成 UTF-8。
rem 两个编码坑：
rem   1) 批处理解析用的是**启动那一刻**的代码页，中途 chcp 改不动它；
rem      UTF-8 的中文会被按 936 拆开，某些字节变成 | 或 ^ 直接把命令拆断。
rem   2) node 打印的是 UTF-8，控制台停在 936 时那几行中文会变乱码，
rem      所以只在跑 node 的那一段切到 65001，回来再切回 936。
rem 双击本文件即可启动。窗口关掉 = 服务器停止。
setlocal
cd /d "%~dp0"

rem ===== 可选配置（不改也能用；只对「这个窗口」生效，不写进系统）=====
rem 要在外网用（公网部署）：把下面三行前面的 rem 删掉，改成你自己的值。
rem   三行要一起开：只开 DX_PUBLIC_URL 不开 DX_PUBLIC，等于「打印了一个域名但没走公网模式」
rem   （限流会按反向代理自己的 IP 算，管理页链接也会写成 http）；
rem   只开域名不设口令会被拒绝启动（理由见启动时打印的那几行）。
rem   口令不需要随机串：30 个字符以上的任意一串就行，但别用 123456。
rem set "DX_PUBLIC=1"
rem set "DX_PUBLIC_URL=https://well.example.com"
rem set "DX_ADMIN_KEY=换成你自己的长口令（30 个字符以上）"
rem 先不起在公网上：上面三行保持注释，启动时在窗口里按提示直接回车即可。

where node >nul 2>nul
if not errorlevel 1 goto run

echo [x] 没找到 Node.js。
echo     请到 https://nodejs.org/ 下载 LTS 版本安装（18 或更高），
echo     装完重开一个新的窗口再双击本文件。
pause
exit /b 1

:run
echo.
echo 正在启动 Well 服务器... 启动后请看下面打印的地址那一行。
echo.
chcp 65001 >nul
node server.mjs
chcp 936 >nul

echo.
echo 服务器已停止。
pause

