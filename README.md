# Keyboard and Mouse Bridge

**English** · [Português](LEIAME.md)

One keyboard and one mouse for two computers on the same desk. Push the pointer past the edge of the screen to move
from one to the other, as in Synergy, without the switch button of an ordinary KVM.

![The pointer moves from one computer to the other through the screen edge, text is typed on each, and copied from one and pasted on the other](docs/imagens/demonstracao.gif)

The idea is to gain productivity by combining a program with a physical device:

- on the **local computer**, this application decides where the keyboard and mouse go;
- a **CH9329 adapter** carries them by cable to the other one, the **remote computer**, which recognizes it as a USB
  keyboard and mouse.

Nothing needs to be installed on the remote computer. Optionally, the same application can run there, in the remote
computer role: both sides talk through the adapter itself, and the monitors and the real pointer position are reported
automatically. Text can also be copied and pasted, and small files sent, between the two computers, in the directions
allowed on the local computer. The current behavior is defined in the
[functional specification](docs/especificacao-funcional.md) (in Portuguese).

The application is available in English, Spanish (Mexico) and Portuguese (Brazil).

## Adapter

![Cable with the CH340 at one end and the CH9329 at the other](docs/imagens/ligacao.jpg)

The adapter is a USB cable with two chips. The **CH340** end goes to the local computer and shows up there as a serial
port. The **CH9329** end goes to the remote computer, which recognizes it as an ordinary USB keyboard and mouse, with
no driver.

## Build and run

Requires 64-bit Windows and Java 21. Maven comes through the Maven Wrapper, which downloads the project's version the
first time: `./mvnw` in PowerShell and Git Bash, `mvnw` in the Command Prompt.

```
./mvnw package
javaw -jar target/kvm.jar
```

Each [release](https://github.com/rafaelbiasi/ponte-teclado-mouse/releases) also comes with a ready-made `kvm.jar`,
which needs only Java 21, and with `kvm.jar.sha256`. To check the download, compare the result of
`Get-FileHash kvm.jar -Algorithm SHA256` (PowerShell) or `certutil -hashfile kvm.jar SHA256` with the hash in that file
or in the release notes.

The class `br.com.rafaelbiasi.kvm.Main` can also be run from the IDE. Only one instance can run at a time.

To contribute, see [CONTRIBUTING.md](CONTRIBUTING.md) (in Portuguese).

## Use

When it opens, the application connects to the adapter (by default, COM3 at 115200) and arms the portals. With the
remote computer on the left, which is the default, push the pointer past the left edge to go and past its right edge
to come back.

- **Other serial devices:** if the adapter does not respond, the application looks for it on the other ports. Opening
  a port can reset some devices, such as an Arduino. Unplug them the first time and then add them to **Ports excluded
  from the search**, in the settings, with **Show advanced options** checked.
- **Multiple monitors:** you can leave through any monitor. On the remote computer, you arrive on the monitor facing
  the portal; on the local one, always on the primary monitor. The height is proportional to the one you left from,
  along the whole edge: going and coming back without moving up or down returns to the same point. After crossing,
  move the pointer away from the edge before going back through it. The side and the monitors of the remote computer
  are in **Settings**, on the "Monitors and portals" tab.
- **Exit and arrival monitors:** **Local exit monitors** chooses through which local monitors you go to the remote
  computer, and **Remote arrival monitors**, with more than one monitor on the remote computer, on which of them the
  pointer arrives. The height is then proportional along the arrival monitors, and you can still come back through any
  monitor. Both choices can also be made by clicking the monitor in the position box.
- **Multiple monitors on the remote computer:** use **Calibrate monitors**.
- **Edge glow:** when the pointer gets close to the portal, a subtle glow lights up on the edge of both computers,
  stronger where the pointer will cross, to show in advance where it will appear. The same happens on the way back.
  The glow stays above the windows but does not take clicks. On the remote computer, it requires the remote
  computer's program. Color, concentration around the pointer (from diffuse to concentrated), thickness, distance and
  turning it off are in **Settings**, on the "Monitors and portals" tab; concentration, thickness and distance are
  advanced options. The color is the same on both computers; to give each one its own, clear "Same color on both computers" and choose the remote computer's color.
- **Num, Caps and Scroll Lock:** they stay synchronized. The remote computer takes on the local computer's state when
  you go there and, while it is in use, the keyboard lights follow the remote computer. This can be turned off in
  **Settings**.
- **Lock the mouse:** Ctrl + Alt + Shift + F11 locks the pointer to the computer it is on. On the local computer, the
  portals stop leading to the remote computer, even when armed; on the remote computer, the return edge stops giving
  control back. The same shortcut unlocks it. The state shows "pointer locked", and the emergency shortcut and
  **Release control** always give control back and remove the lock.
- **Mouse jiggler:** keeps the remote computer active by moving its pointer from time to time, without taking or
  giving back control. Turn it on and off with the **Start mouse jiggler** button in the main window or from the tray
  icon menu. The movement (minimal, small square, small circle, zigzag, back and forth, small, medium or large random,
  or a custom one, drawn or written), the interval, fixed or drawn at random between a minimum and a maximum, and
  turning it on when the application starts are in **Settings**, on the "Mouse jiggler" tab. Every movement ends where
  it started. With the remote computer in control, it only happens after a whole interval without using the keyboard
  and mouse there, and never with a key or button pressed. If you move the mouse during the movement, it stops at
  once, and the pointer follows your mouse.

| Shortcut | Action |
|---|---|
| Ctrl + Alt + Shift + F12 | Emergency: hands control back immediately and disarms the portals |
| Ctrl + Alt + Shift + F11 | Locks the mouse to the current computer, or unlocks it |
| Ctrl + Alt + Shift + F10 | Sends Ctrl+Alt+Del to the remote computer |
| Ctrl + Alt + Shift + F9 | Moves the pointer to the center of the remote computer's primary monitor |

### On the remote computer (optional)

Copy the same `kvm.jar` and run it once with the remote computer role. The role is remembered.

```
javaw -jar kvm.jar --papel=remoto
```

In this role, the application does not capture the keyboard and mouse nor use serial ports: it stays in the tray and
reports to the local computer the monitors, the pointer speed and, at 115200, the real pointer position. With that,
calibration and the extra push are no longer needed. To go back to the normal role, use the button in the window or
`--papel=local`. Without the program, everything works as before.

**Pairing:** on the first connection, both computers show a 6-digit code. Confirm on both only if it is the same.
Later connections are automatic. If one of the computers asks again without you having reinstalled anything, refuse:
another identity is presenting itself. To pair again, delete the `canal.chave` file from the settings folder and
reopen the application. If that file cannot be read, the application keeps it as `canal.chave.invalida` and asks for
pairing again.

**Copy and paste** is off by default. To use it, turn on each direction on the local computer, in **Settings → Remote
program**: from the local computer to the remote one, and from the remote computer to the local one. The remote computer
follows that choice and has none of its own. Only text is sent, and only what is copied after that. The text is
compressed; if it is still over 256 KB (a limit set on the local computer, for both computers and also for files),
sending waits for the **Send copy** button, which warns that sending will be slow and shows the size and the estimated
time (about 7 KB/s with the mouse still, 5 to 9 times slower with the mouse in use) before asking for confirmation.
Above 4 MB, nothing is sent. Passwords copied from password managers are not sent. A new copy replaces the one being
sent.

**Sending files** is off by default. As with copy and paste, turn on each direction on the local computer, in
**Settings → Remote program**: from the local computer to the remote one, and from the remote computer to the local
one. The remote computer follows that choice and has none of its own. Each computer chooses the single folder for the
files it receives (by default, Downloads): the local one in **Settings**, the remote one in its own window. Use
**Send file...** in the **Transfers** area to choose a file, of up to 64 MB. Above 256 KB compressed, the application
warns that sending will be slow, with the size and the estimated time, and asks for confirmation. One file goes at a
time, compressed and encrypted like copied text, and it pauses while copied text is being sent, continuing on its own
afterwards. While it arrives, the file has a temporary name (`~ponte-....parcial`) in the folder; it only gets its
name after being checked, never replaces an existing file (it becomes `name (1).ext`) and is never opened. If the cable
or the channel drops, sending continues from where it stopped when the channel returns. **Cancel file**, on either
computer, stops it and erases what had arrived.

Before the first use, validate the adapter's channel, with the Bridge closed on the local computer, by running on both
computers at the same time, in a console:

```
java -jar kvm.jar --teste-canal
```

On the local computer, `--porta=COM3 --velocidade=115200` replace the remembered values. The test sends no keys or
movements and writes nothing to the adapter.

The settings are kept in `%APPDATA%\PonteTecladoMouse`. To use another folder: `-Dkvm.home=<folder>`.

**Language:** the application is in English, Spanish (Mexico) and Portuguese (Brazil). The first time, it follows the
Windows language (any other language uses English). To change it, use **Language** in **Settings → Application** or
in the remote computer's window; the new language applies when the application is reopened, which it offers to do.

**Erase data and exit**, in **Settings** (or in the remote computer's window), erases everything the application saved
on the computer and closes it: the settings folder, with the channel identity and the log file, starting with
Windows, and the libraries that JNA and FlatLaf extract to the temporary folder. Only the `.jar` remains. When opened
again, it starts as it did the first time, and pairing must be done again.

With an administrator window in the foreground, Windows does not allow holding back input, and control returns to the
local computer. To use the remote computer in that situation, run the application as administrator.

## Command line

```
javaw -jar kvm.jar [options]
```

Without options, the application opens in the remembered role, which on the first run is the local computer. The
options that write to the console, such as `--versao` and `--teste-canal`, need `java` instead of `javaw`. The option
names are the same in every language.

| Option | Effect |
|---|---|
| `--papel=local` or `--papel=remoto` | Chooses the role of this computer (local or remote), remembers it and opens the application in it |
| `--teste-canal[=seconds]` | Tests the adapter's channel in the remembered role, shows the result in the console and exits, without opening the application. Lasts 20 seconds, or the given time, from 1 to 3600 |
| `--porta=COM3` | In the channel test, on the local computer, uses this port instead of the remembered one |
| `--velocidade=115200` | In the channel test, on the local computer, uses this baud rate instead of the remembered one |
| `--versao` | Shows the version and the source commit and exits, without opening the application |

- `--papel` can be combined with `--teste-canal`: the role is remembered and the test uses the new role.
- `--porta` and `--velocidade` do not change the settings and are ignored outside the channel test.
- The channel test uses the port: on the local computer, only with the Bridge closed. It sends no keys or movements
  and writes nothing to the adapter.

The settings folder is a Java property, given before `-jar`:

```
javaw -Dkvm.home=C:\path\to\folder -jar kvm.jar
```

**Exit codes:** 0 on success; 1 if the channel test fails or receives an invalid value, or if the application cannot
be opened; 2 for an unknown option or an invalid role. For option errors, the list of options is shown.

## Windows

The images show the application without a connection to the adapter. Once connected, the status and the action
buttons reflect the use.

### Main window

![Main window, still disconnected](docs/imagens/en-US/tela-principal.png)

Opens when the application starts on the local computer and is updated continuously.

- **Header:** the highlighted state (Disconnected, Local, Remote or Failure), with its icon and whether the portals
  are armed and whether the pointer is locked, the last message and a reminder of the emergency shortcut. The portals
  are armed on connecting; **Disarm portals** turns off crossing through the edge, and **Arm portals** turns it back
  on, for example after the emergency shortcut. **Release control** returns the keyboard and mouse to the local
  computer, disarms the portals and removes the pointer lock, at any time.
- **Connection:** port, baud rate and address of the adapter. **Connect** uses these values; **Locate** looks for the
  adapter on the available ports.
- **Status:** the local monitor the pointer left from, the monitor and the pointer position on the remote computer
  (exact, estimated or real), the adapter's confirmed and pending commands, the remote keyboard lights, the remote
  computer's program and the mouse jiggler, with the time until the next movement.
- **Monitors:** next to the status, name, position and size of each monitor of the local computer.
- **Transfers:** copy and paste and files, each with its status, progress bar and cancel button: **Send copy** appears
  when a large copied text is waiting for confirmation, and **Send file...** chooses a file to send.
- **Actions:** send Ctrl+Alt+Del, move the pointer to the center of the remote primary monitor, start and stop the
  mouse jiggler, calibrate the remote monitors, read and write the adapter's baud rate and open the settings. Buttons
  that depend on the adapter are unavailable without a connection; the mouse jiggler can be turned on before and waits
  for the connection.
- **Log:** events with their time, such as connections, control switches and failures. It never contains what is
  typed.

### Tray icon

Shows the state by color and shape. The icon's menu opens the window, connects or disconnects, arms or disarms the
portals, releases control, sends Ctrl+Alt+Del, starts and stops the mouse jiggler and exits the application.

| Icon | State |
|---|---|
| <img src="docs/imagens/icone-desconectado.png" width="24" alt="Gray circle"> | Disconnected |
| <img src="docs/imagens/icone-local.png" width="24" alt="Hollow green monitor"> | Local, with the portals disarmed |
| <img src="docs/imagens/icone-local-armado.png" width="24" alt="Filled green monitor"> | Local, with the portals armed |
| <img src="docs/imagens/icone-remoto.png" width="24" alt="Blue arrow"> | Remote: keyboard and mouse on the remote computer |
| <img src="docs/imagens/icone-falha.png" width="24" alt="Red X"> | Failure: control returned to the local computer |

### Settings

Opened with the **Settings** button, with the tabs on the left. Hovering over the **?** next to each item explains it and shows its limits, and
the **Default** button restores its default. **Restore all defaults** applies to every tab, and nothing changes until
**Save**; **Cancel** discards the changes.

**Show advanced options**, at the bottom, shows or hides the options that rarely need to change, the Advanced tab
included. It starts unchecked and is remembered, even after **Cancel**. When shown, each advanced option has a thin
bar in the theme's accent color on its left margin, and its help says it is advanced. Hidden options still apply:
while they are hidden, the checkbox tells how many are not at their default, as in "Show advanced options (changed:
3)", and **Restore all defaults** restores them too. If **Save** refuses a value, the window shows the item, advanced
or not. The images show every option, with the checkbox checked.

**Connection:** port, baud rate and address used on startup, the automatic search for the adapter, the ports it
should avoid and reconnection after a failure.

![Connection tab of the settings](docs/imagens/en-US/configuracoes-conexao.png)

**Monitors and portals:** on the left, the local monitors in their real arrangement and all the remote computer's
monitors, numbered as "Remote 1", "Remote 2". Drag the remote computer to the side where it is; it is placed facing the
portals, in orange, with the arrival edges in green and a band joining the two. Monitors outside the exit or arrival
choice are dimmed, and clicking a monitor includes or removes it. On the right, reproduce the remote computer's
monitors, with resolution and primary monitor. Below, the portal rules: which edges, the local exit monitors, the
remote arrival monitors, when to disarm and restore them, the distances that prevent accidental crossings and the edge
glow. With the remote computer's program in use, the monitors are reported by it.

![Monitors and portals tab of the settings](docs/imagens/en-US/configuracoes-tela-e-portais.png)

**Mouse, keyboard and shortcuts:** pointer sensitivity, wheel, side buttons, media keys, synchronization of Num, Caps
and Scroll Lock, and the four shortcuts.

![Mouse, keyboard and shortcuts tab of the settings](docs/imagens/en-US/configuracoes-mouse-teclado-atalhos.png)

**Mouse jiggler:** turning it on when the application starts, the movement and the interval. **Custom** uses the
movement in the field next to it: x,y steps in remote computer pixels, with a positive x to the right and a positive y
down, separated by semicolons. For example, `20,0; 0,20; -20,0` makes three sides of a square, and the application
adds the fourth, back to the starting point; the item's help (**?**) has the format and the examples. The movement
starts wherever the pointer is, and long steps are made little by little. **Draw...** opens a sheet the size of the
remote computer's monitors, which are shown on it: choose a shape (freehand, line, rectangle, square, circle,
ellipse, triangle, diamond or star) and drag over the sheet. Ctrl + mouse wheel, or the buttons below it, zoom in
and out. The movement's text appears below and can be edited right there, with the drawing following it. Only the
fields of the chosen movement and interval are enabled.

![Mouse jiggler tab of the settings](docs/imagens/en-US/configuracoes-movimento-automatico.png)

**Application:** start with Windows, behavior on minimize and on close, notifications, log size, writing the log to a
file, the language, the theme and the role of this computer.

![Application tab of the settings](docs/imagens/en-US/configuracoes-aplicacao.png)

**Remote program:** use of the remote computer's program, pointer speed with the real position, the two directions
of copy and paste and the two directions of sending files, off by default, the limit above which copied text and
files ask for confirmation, and the folder for files received on this computer. The settings that apply to both
computers are only here, and the local computer sends them to the remote one; each computer has its own folder.

![Remote program tab of the settings](docs/imagens/en-US/configuracoes-programa-remoto.png)

**Advanced:** timeouts, limits of the send queue and how mouse buttons are sent. In general, they do not need to be
changed, and the tab only appears with **Show advanced options** checked.

![Advanced tab of the settings](docs/imagens/en-US/configuracoes-avancadas.png)

### Themes

The **Theme** setting, in the Application tab, changes the look of every window, title bar included, at once and
without reopening. The chosen theme shows up while the settings are open; **Cancel** goes back to the saved one.
**Automatic**, the default, follows the light or dark mode of Windows, and its high contrast, if turned on. Every theme
keeps the text readable, with a contrast of at least 4.5:1 (7:1 in high contrast). The tray icon and the edge glow do
not change with the theme.

![The main window in each theme](docs/imagens/en-US/temas.png)

### Calibrate monitors

With more than one monitor on the remote computer and without its program, the **Calibrate monitors** button opens a
wizard. For each monitor, the application moves the pointer from one edge to the opposite one, and the user adjusts the
displacement until it touches that edge. At the end, the pointer tours the monitors for checking. It is only available
with the adapter connected and control on the local computer; while the wizard is open, the portals do not work.

### Remote computer window

![Window of the remote computer role, searching for the adapter](docs/imagens/en-US/tela-computador-remoto.png)

Appears when the application runs with `--papel=remoto`. Closing the window does not exit it; it stays in the tray.

- **Status:** "Adapter not found", "Waiting for the local computer", "Connected to the local computer", "Version
  incompatible with the local computer's" or "Disabled due to data with an invalid tag", with the reason when there
  is a problem.
- **Monitors reported to the local computer:** position, size and scale of each monitor of this computer.
- **Transfers:** copy and paste and files, in the directions chosen on the local computer, with progress bars,
  **Send copy**, **Cancel copy**, **Send file...** and **Cancel file**. Below them, the folder for files received on
  this computer, which is its own choice.
- **Actions:** **Use as local computer** reopens the application in the normal role; **Language** chooses the
  language, which applies on reopening; **Theme** chooses the theme of this computer, at once; **Exit** closes it.
- **Log:** the events on this side.

## Privacy and security

- **What is typed is not stored**, and the application does not use the network. The event log stays in memory and,
  if enabled in **Settings → Application** (an advanced option), also in `registro.txt`, in the settings folder, with
  the same content.
- **Copy and paste** only works in the directions allowed on the local computer. The text goes through the adapter's
  cable, and the log shows only its size, never its content.
- **Files** are only sent when you choose them, and only in the directions allowed on the local computer. They
  arrive only in the chosen folder: received names cannot point outside it, no file is replaced and nothing is opened
  or run. The log shows the name and the size, never the content.
- **The channel between the computers is encrypted and authenticated** (ChaCha20-Poly1305), with new keys on every
  connection, and only works between paired computers. Each one's identity is kept in `canal.chave`, protected by
  Windows for the user.
- **With local control**, the keyboard and mouse work normally. The application only recognizes the shortcuts and the
  pointer reaching the edge.
- **With remote control**, input goes straight to the adapter, and the local pointer stays hidden until you come
  back. The window and the tray icon show which computer is in use.
- **Only the physical keyboard and mouse** control the remote computer. Input generated by programs, such as the
  on-screen keyboard, AutoHotkey or a remote access program on the local computer, is never sent to it nor triggers
  shortcuts or portals. With remote control, it is discarded.
- **On the remote computer**, the application uses the adapter's channel alone: other programs neither read what
  arrives nor send through it. Names received from the remote computer are always shown as plain text.
- **If the application is forcibly closed**, a small helper process restores the pointer, tries to release the keys
  and ends.

Use it on your own computers or with the authorization of whoever is responsible for them.

## Code

In `src/main/java/br/com/rafaelbiasi/kvm`:

- `base`: log, version and files written by the application, used by every package
- `core`: rules for crossing, returning, keyboard, session and monitors, with no dependency on Windows or the adapter
- `adapter`: CH9329 protocol, send queue, search and reconnection, and the channel through the adapter on the local
  computer
- `channel`: data channel with the remote computer's program (format, acknowledgment and retransmission)
- `remote`: the remote computer role, with no dependency on Windows
- `clipboard`: copy and paste through the channel, the same in both roles
- `files`: sending files through the channel, the same in both roles and with no dependency on Windows
- `windows`: routing of the keyboard and mouse, pointer, single instance and recovery helper process
- `i18n`: languages and texts; the translations are in `src/main/resources/br/com/rafaelbiasi/kvm/i18n`
- `config` and `ui`: settings and interface, with the themes drawn by [FlatLaf](https://www.formdev.com/flatlaf/)

Each package only uses those in the layers below it, which `ArchitectureTest` checks on every build.

The adapter's protocol is in Annex A of the [specification](docs/especificacao-funcional.md), and the channel's, in
Annex B. Guidelines for coding agents are in [AGENTS.md](AGENTS.md). Comments and technical documentation are in
Portuguese.

The images of the windows and icons, in `docs/imagens`, are made again by a command, after committing the interface
change, so that the version in the title does not show uncommitted changes. The windows are captured in English, in
`docs/imagens/en-US`, for this README, and in Portuguese, in `docs/imagens/pt-BR`, for the LEIAME:

```
./mvnw test -Dtest=DocumentationImages -Dkvm.capturas=true
```

It builds only the windows, with the default settings and a temporary folder: it does not use the adapter, does not
capture the keyboard and mouse and can run with the Bridge open. The windows appear for a few seconds, and their log
shows the monitors of the computer where the command runs. `ligacao.jpg` and `demonstracao.gif` are made by hand.

The command also writes to `textos.txt`, in each language's folder, the texts that the images show. When the
interface starts showing others, or an icon changes, the tests warn on commit and in CI that the images are out of
date, without preventing the commit.

### Loopback tests

With both ends of the adapter's cable on the same computer, a set of tests uses the real adapter in both roles: the
serial port, as the local computer, and the USB, as the remote computer, with the remote computer's program on the
real channel. They do not run on commit or in CI, only when asked for, with the Bridge closed:

```
./mvnw test -Dtest=LoopbackAcceptance -Dkvm.laco=true
```

During the tests, about two minutes at 115200, a dark window covers the monitors and this computer's keyboard and mouse
are blocked: nothing the adapter types or clicks reaches the open programs. **Esc** cancels. The port and the speed
come from the Bridge's settings, which are only read, or from `-Dkvm.laco.porta=COM3` and
`-Dkvm.laco.velocidade=115200`. Nothing is written to the adapter, and the clipboard is not touched. The procedure is
in Annex C.8 of the [specification](docs/especificacao-funcional.md).

## Use of AI

The application was developed with the help of AI: [Claude Code](https://claude.com/claude-code), from Anthropic,
wrote code, tests and documentation under the author's direction.

## License

[MIT](LICENSE).
