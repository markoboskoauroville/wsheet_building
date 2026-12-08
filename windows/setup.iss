#define N GetEnv("APP_N")
[Setup]
AppId={{8E1B5C0A-6F0D-4C55-9C0B-5A6C0D9E7A18}
AppName=Worksheet
AppVersion={#N}
AppVerName=Worksheet {#N}
AppPublisher=Worksheet
DefaultDirName={autopf}\Worksheet
DisableProgramGroupPage=yes
DisableDirPage=auto
PrivilegesRequired=lowest
OutputDir=out
OutputBaseFilename=worksheet-windows-setup
Compression=lzma2
SolidCompression=yes
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
ChangesAssociations=yes
UninstallDisplayIcon={app}\Worksheet.exe
WizardStyle=modern
CloseApplications=yes

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; Flags: unchecked

[Files]
Source: "publish\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{autoprograms}\Worksheet"; Filename: "{app}\Worksheet.exe"
Name: "{autodesktop}\Worksheet"; Filename: "{app}\Worksheet.exe"; Tasks: desktopicon

[Registry]
Root: HKA; Subkey: "Software\Classes\.wsheet"; ValueType: string; ValueName: ""; ValueData: "Worksheet.Sheet"; Flags: uninsdeletevalue
Root: HKA; Subkey: "Software\Classes\Worksheet.Sheet"; ValueType: string; ValueName: ""; ValueData: "Worksheet sheet"; Flags: uninsdeletekey
Root: HKA; Subkey: "Software\Classes\Worksheet.Sheet\DefaultIcon"; ValueType: string; ValueName: ""; ValueData: "{app}\Worksheet.exe,0"
Root: HKA; Subkey: "Software\Classes\Worksheet.Sheet\shell\open\command"; ValueType: string; ValueName: ""; ValueData: """{app}\Worksheet.exe"" ""%1"""

[Run]
Filename: "{app}\Worksheet.exe"; Description: "{cm:LaunchProgram,Worksheet}"; Flags: nowait postinstall skipifsilent
