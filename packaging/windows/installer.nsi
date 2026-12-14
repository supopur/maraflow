; MaraFlow Windows Installer (NSIS Modern UI 2)
Unicode true
SetCompressor /SOLID lzma

!ifndef APP_NAME
  !define APP_NAME "MaraFlow"
!endif
!ifndef APP_VERSION
  !define APP_VERSION "1.0.0"
!endif
!ifndef VENDOR
  !define VENDOR "Maramat"
!endif
!ifndef SOURCE_DIR
  !define SOURCE_DIR "..\..\dist\win\MaraFlow"
!endif
!ifndef ICON_FILE
  !define ICON_FILE "..\..\src\main\resources\icons\MaraFlow.ico"
!endif
!ifndef OUT_FILE
  !define OUT_FILE "..\..\dist\win\MaraFlow-${APP_VERSION}-Setup.exe"
!endif

!define REG_UNINSTALL "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP_NAME}"

Name "${APP_NAME} ${APP_VERSION}"
OutFile "${OUT_FILE}"
InstallDir "$PROGRAMFILES64\${APP_NAME}"
InstallDirRegKey HKLM "Software\${VENDOR}\${APP_NAME}" "InstallDir"
RequestExecutionLevel admin

!include "MUI2.nsh"
!include "LogicLib.nsh"
!include "FileFunc.nsh"
!include "Sections.nsh"

; Set by /UPDATE: the app started this installer itself (Help > Check for Updates), together with /S.
Var IsUpdate

!define MUI_ABORTWARNING
!define MUI_ICON "${ICON_FILE}"
!define MUI_UNICON "${ICON_FILE}"
!define MUI_FINISHPAGE_RUN "$INSTDIR\${APP_NAME}.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Launch ${APP_NAME}"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

!insertmacro MUI_LANGUAGE "English"

Section "${APP_NAME} (required)" SecCore
  SectionIn RO
  Call WaitForAppExit
  ; Replace the whole jpackage image, so files a newer version no longer ships do not linger.
  ${If} ${FileExists} "$INSTDIR\${APP_NAME}.exe"
    RMDir /r "$INSTDIR\app"
    RMDir /r "$INSTDIR\runtime"
  ${EndIf}
  SetOutPath "$INSTDIR"
  File /r "${SOURCE_DIR}\*.*"

  WriteRegStr HKLM "Software\${VENDOR}\${APP_NAME}" "InstallDir" "$INSTDIR"
  WriteUninstaller "$INSTDIR\Uninstall.exe"

  ; Add/Remove Programs metadata
  WriteRegStr HKLM "${REG_UNINSTALL}" "DisplayName" "${APP_NAME}"
  WriteRegStr HKLM "${REG_UNINSTALL}" "DisplayVersion" "${APP_VERSION}"
  WriteRegStr HKLM "${REG_UNINSTALL}" "Publisher" "${VENDOR}"
  WriteRegStr HKLM "${REG_UNINSTALL}" "DisplayIcon" "$INSTDIR\${APP_NAME}.exe"
  WriteRegStr HKLM "${REG_UNINSTALL}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKLM "${REG_UNINSTALL}" "NoModify" 1
  WriteRegDWORD HKLM "${REG_UNINSTALL}" "NoRepair" 1

  ; Start Menu shortcuts
  CreateDirectory "$SMPROGRAMS\${APP_NAME}"
  CreateShortCut "$SMPROGRAMS\${APP_NAME}\${APP_NAME}.lnk" "$INSTDIR\${APP_NAME}.exe" "" "$INSTDIR\${APP_NAME}.exe" 0
  CreateShortCut "$SMPROGRAMS\${APP_NAME}\Uninstall ${APP_NAME}.lnk" "$INSTDIR\Uninstall.exe" "" "$INSTDIR\Uninstall.exe" 0
SectionEnd

Section "Desktop Shortcut" SecDesktop
  CreateShortCut "$DESKTOP\${APP_NAME}.lnk" "$INSTDIR\${APP_NAME}.exe" "" "$INSTDIR\${APP_NAME}.exe" 0
SectionEnd

Section "USB driver for firmware updates" SecDfuDriver
  InitPluginsDir
  SetOutPath "$PLUGINSDIR"
  File "..\dfu-util\windows\qmk_driver_installer.exe"
  File "..\dfu-util\windows\drivers.txt"
  DetailPrint "Installing USB driver for STM32 firmware updates..."
  nsExec::ExecToLog '"$PLUGINSDIR\qmk_driver_installer.exe" --all "$PLUGINSDIR\drivers.txt"'
  Pop $0
  DetailPrint "USB driver installer exited with code $0."
  ${If} $0 == 0
    WriteRegDWORD HKLM "Software\${VENDOR}\${APP_NAME}" "DfuDriver" 1
  ${EndIf}
SectionEnd

!insertmacro MUI_FUNCTION_DESCRIPTION_BEGIN
  !insertmacro MUI_DESCRIPTION_TEXT ${SecCore} "Install ${APP_NAME} application and minimal embedded runtime."
  !insertmacro MUI_DESCRIPTION_TEXT ${SecDesktop} "Create a shortcut on the Desktop."
  !insertmacro MUI_DESCRIPTION_TEXT ${SecDfuDriver} "Install the WinUSB driver needed to update PLC firmware over USB."
!insertmacro MUI_FUNCTION_DESCRIPTION_END

Function .onInit
  ${GetParameters} $R0
  ClearErrors
  ${GetOptions} $R0 "/UPDATE" $R1
  ${IfNot} ${Errors}
    StrCpy $IsUpdate 1
    ; an update keeps the user's choice: the desktop shortcut is only renewed if it is there
    ${IfNot} ${FileExists} "$DESKTOP\${APP_NAME}.lnk"
      !insertmacro UnselectSection ${SecDesktop}
    ${EndIf}
    ClearErrors
    ReadRegDWORD $R1 HKLM "Software\${VENDOR}\${APP_NAME}" "DfuDriver"
    ${IfNot} ${Errors}
    ${AndIf} $R1 == 1
      !insertmacro UnselectSection ${SecDfuDriver}
    ${EndIf}
  ${EndIf}
FunctionEnd

; The app exits right after starting an update; its .exe stays locked until the process is gone.
Function WaitForAppExit
  StrCpy $R2 0
  ${DoWhile} ${FileExists} "$INSTDIR\${APP_NAME}.exe"
    ClearErrors
    FileOpen $R3 "$INSTDIR\${APP_NAME}.exe" a
    ${IfNot} ${Errors}
      FileClose $R3
      ${Break}
    ${EndIf}
    IntOp $R2 $R2 + 1
    ${If} $R2 > 120
      MessageBox MB_OK|MB_ICONSTOP "${APP_NAME} is still running. Close it and run the installer again." /SD IDOK
      Abort
    ${EndIf}
    Sleep 500
  ${Loop}
FunctionEnd

Function .onInstSuccess
  ${If} $IsUpdate == 1
    ; started through Explorer so the app runs as the signed-in user, not with the installer's admin rights
    Exec '"$WINDIR\explorer.exe" "$INSTDIR\${APP_NAME}.exe"'
  ${EndIf}
FunctionEnd

Section "Uninstall"
  Delete "$DESKTOP\${APP_NAME}.lnk"
  RMDir /r "$SMPROGRAMS\${APP_NAME}"
  RMDir /r "$INSTDIR"

  DeleteRegKey HKLM "${REG_UNINSTALL}"
  DeleteRegKey HKLM "Software\${VENDOR}\${APP_NAME}"
SectionEnd
