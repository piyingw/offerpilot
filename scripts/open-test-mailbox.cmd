@echo off
python "%~dp0account_mailbox.py" --directory "%~dp0..\.account-runtime\mailbox" --open
if errorlevel 1 pause
