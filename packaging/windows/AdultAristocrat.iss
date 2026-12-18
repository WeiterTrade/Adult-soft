; Установщик Adult Aristocrat (Inno Setup 6)
; Сборка: ISCC.exe /DMyAppVersion=1.0.5 [/DWin7] AdultAristocrat.iss
; Без /DWin7 — установщик для Windows 10/11, с /DWin7 — для Windows 7 SP1 / 8.1.

#ifndef MyAppVersion
  #define MyAppVersion "1.0.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\..\composeApp\build\compose\binaries\main\app\AdultAristocrat"
#endif
#define MyAppName "Adult Aristocrat"
#ifdef Win7
  #define Suffix "win7"
#else
  #define Suffix "win10-11"
#endif
; Windows 7: запуск через javaw с отрисовкой OpenGL (кавычки внутри значения удваиваются)
#define Win7Exe "{app}\runtime\bin\javaw.exe"
#define Win7Base '-Dfile.encoding=UTF-8 -Xmx1024m ""-Dcompose.application.resources.dir={app}\app\resources"" -cp ""{app}\app\*"" com.adultaristocrat.cinema.MainKt'
#define Win7Args "-Dskiko.renderApi=OPENGL " + Win7Base
#define Win7ArgsSoft "-Dskiko.renderApi=SOFTWARE " + Win7Base

[Setup]
AppId={{8D3C6F0E-6B1A-4F7E-9D4C-2A7E5B1C9F30}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppVerName={#MyAppName} {#MyAppVersion}
AppPublisher={#MyAppName}
DefaultDirName={autopf}\{#MyAppName}
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
OutputDir=..\..\out
OutputBaseFilename=AdultAristocrat-{#MyAppVersion}-{#Suffix}-setup
SetupIconFile=setup.ico
UninstallDisplayIcon={app}\AdultAristocrat.ico
UninstallDisplayName={#MyAppName}
WizardStyle=modern
WizardImageFile=wizard.bmp,wizard@2x.bmp
WizardSmallImageFile=wizard-small.bmp,wizard-small@2x.bmp
ShowLanguageDialog=yes
LanguageDetectionMethod=uilanguage
Compression=lzma2/max
SolidCompression=yes
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
PrivilegesRequiredOverridesAllowed=dialog
CloseApplications=yes
#ifdef Win7
MinVersion=6.1sp1
#else
MinVersion=10.0
#endif

[Languages]
Name: "ru"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[CustomMessages]
ru.StartMenuIcon=Добавить ярлык в меню «Пуск»
en.StartMenuIcon=Create a Start Menu shortcut
ru.Shortcuts=Ярлыки:
en.Shortcuts=Shortcuts:
ru.LaunchApp=Запустить {#MyAppName}
en.LaunchApp=Launch {#MyAppName}
ru.SoftwareShortcut={#MyAppName} (программная отрисовка)
en.SoftwareShortcut={#MyAppName} (software rendering)

[Tasks]
Name: "startmenuicon"; Description: "{cm:StartMenuIcon}"; GroupDescription: "{cm:Shortcuts}"
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:Shortcuts}"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "setup.ico"; DestDir: "{app}"; DestName: "AdultAristocrat.ico"; Flags: ignoreversion

[Icons]
#ifdef Win7
Name: "{group}\{#MyAppName}"; Filename: "{#Win7Exe}"; Parameters: "{#Win7Args}"; WorkingDir: "{app}"; IconFilename: "{app}\AdultAristocrat.ico"; Tasks: startmenuicon
Name: "{group}\{cm:SoftwareShortcut}"; Filename: "{#Win7Exe}"; Parameters: "{#Win7ArgsSoft}"; WorkingDir: "{app}"; IconFilename: "{app}\AdultAristocrat.ico"; Tasks: startmenuicon
Name: "{autodesktop}\{#MyAppName}"; Filename: "{#Win7Exe}"; Parameters: "{#Win7Args}"; WorkingDir: "{app}"; IconFilename: "{app}\AdultAristocrat.ico"; Tasks: desktopicon
#else
Name: "{group}\{#MyAppName}"; Filename: "{app}\AdultAristocrat.exe"; WorkingDir: "{app}"; IconFilename: "{app}\AdultAristocrat.ico"; Tasks: startmenuicon
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\AdultAristocrat.exe"; WorkingDir: "{app}"; IconFilename: "{app}\AdultAristocrat.ico"; Tasks: desktopicon
#endif
Name: "{group}\{cm:UninstallProgram,{#MyAppName}}"; Filename: "{uninstallexe}"; Tasks: startmenuicon

[Run]
#ifdef Win7
Filename: "{#Win7Exe}"; Parameters: "{#Win7Args}"; WorkingDir: "{app}"; Description: "{cm:LaunchApp}"; Flags: nowait postinstall skipifsilent
; Автообновление (тихая установка из программы) — сразу запускаем новую версию
Filename: "{#Win7Exe}"; Parameters: "{#Win7Args}"; WorkingDir: "{app}"; Flags: nowait; Check: WizardSilent
#else
Filename: "{app}\AdultAristocrat.exe"; WorkingDir: "{app}"; Description: "{cm:LaunchApp}"; Flags: nowait postinstall skipifsilent
; Автообновление (тихая установка из программы) — сразу запускаем новую версию
Filename: "{app}\AdultAristocrat.exe"; WorkingDir: "{app}"; Flags: nowait; Check: WizardSilent
#endif

[UninstallDelete]
; создаётся при установке, поэтому сам установщик о нём не знает
Type: files; Name: "{app}\server.cfg"

[Code]
// Личный установщик: программа дописывает в конец этого файла настройки (адрес сервера).
// Формат хвоста: <JSON><длина JSON 8 цифр>AA-SERVER-PAYLD!
// При установке сохраняем их в {app}\server.cfg — программа прочитает адрес оттуда.
// Файл читаем целиком через LoadStringFromFile: TFileStream.ReadBuffer в Inno Setup 6.2.2
// не заполняет AnsiString, и адрес сервера молча терялся.
function ReadServerPayload(): AnsiString;
var
  Data: AnsiString;
  Size, Len: Integer;
begin
  Result := '';
  if not LoadStringFromFile(ExpandConstant('{srcexe}'), Data) then
  begin
    Log('server.cfg: не удалось прочитать установщик');
    Exit;
  end;
  Size := Length(Data);
  if Size < 24 then Exit;
  if Copy(Data, Size - 15, 16) <> 'AA-SERVER-PAYLD!' then Exit; // общая сборка
  Len := StrToIntDef(String(Copy(Data, Size - 23, 8)), 0);
  if (Len <= 0) or (Len > 4000) or (Len > Size - 24) then Exit;
  Result := Copy(Data, Size - 24 - Len + 1, Len);
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  S: AnsiString;
begin
  if CurStep = ssPostInstall then
  begin
    S := ReadServerPayload();
    if S <> '' then
      SaveStringToFile(ExpandConstant('{app}\server.cfg'), S, False);
  end;
end;

