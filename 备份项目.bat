@echo off
setlocal
chcp 65001 >nul
pushd "%~dp0" || exit /b 1
python -X utf8 "scripts\project.py" backup
set "result=%errorlevel%"
popd
if not defined MIAOJI_NO_PAUSE pause
exit /b %result%
