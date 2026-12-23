#!/bin/sh
# Well 服务器 · Linux 启动脚本
#
# 用法：
#   chmod +x start.sh
#   ./start.sh
#
# 启动后请看窗口里打印的「手机请填：http://…」那一行，把地址填进 App。

set -e
# 切到脚本自己所在的目录：这样不管从哪里敲这个脚本，data.json 都落在同一个文件夹里
cd "$(dirname "$0")"

if ! command -v node >/dev/null 2>&1; then
    echo "[x] 没找到 Node.js。" >&2
    echo "    请先装 Node.js 18 或更高版本：" >&2
    echo "      Debian / Ubuntu：sudo apt install nodejs npm" >&2
    echo "      或者到 https://nodejs.org/ 下载 LTS 版（用 tar 包解压后把 bin 加进 PATH）" >&2
    exit 1
fi

echo
echo "正在启动 Well 服务器… 启动后请看下面「手机请填：」那一行地址。"
echo
exec node server.mjs
