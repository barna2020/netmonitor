@echo off
title Netmonitor PC
chcp 65001 >nul
cd /d "%~dp0"
where py >nul 2>nul
if %errorlevel%==0 (py -3 netmonitor_pc.py) else (python netmonitor_pc.py)
pause
