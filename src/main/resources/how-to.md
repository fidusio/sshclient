# How to Use JSSH

JSSH is a GUI SSH client. This guide covers connecting, working in the
terminal, adjusting text size, transferring files, tunneling ports, X11
forwarding, and managing keys.

## Connecting to a server

1. Click **Connect** on the toolbar, or **File → Connect** (**Ctrl+N**).
2. Enter the **Host**, **Port** (default 22), and **Username**.
3. Choose an authentication method:
   - **Password** — type your password.
   - **Public key** — check *Use public key authentication* and select your key
     file (e.g. `~/.ssh/id_ed25519`). Enter the passphrase if the key has one.
4. Optionally adjust the **Terminal** tab (terminal type, size, X11 forwarding).
5. Click **Connect**.

The first time you connect to a host, JSSH shows the server's key fingerprint
(OpenSSH SHA-256 format, matching `ssh-keygen -lf`). Accept it to remember the
host; it is stored in `~/.jssh/known_hosts`. If a known host's key later changes,
you get a warning — investigate before accepting.

### Saved connections (profiles)

In the Connect dialog, use **Save** / **Save As...** to store the current
settings as a named profile, then pick it from the dropdown next time. Profiles
live in `~/.jssh/connections/`.

### Quick Connect

**File → Quick Connect** (or the toolbar) accepts `user@host`, `user@host:port`,
or `user@[ipv6]:port`, then prompts for a password.

## Working in the terminal

- Standard VT100/ANSI terminal with scrollback and 256-color support.
- **Copy/paste:** select text to copy; **Ctrl+Shift+V** (or right-click) to
  paste. **Ctrl+Shift+C** copies the selection in the terminal. Line endings in
  pasted text are converted to the remote host's convention (LF for Unix-like
  hosts, CR for Windows OpenSSH) — override it per profile with the
  **Paste newline** setting on the Terminal tab of the connect dialog — and
  bracketed paste is honoured so editors such as vim/nano don't auto-indent
  pasted blocks.
- **Alt+key** sends Meta (ESC + key) like xterm, so readline/emacs bindings
  such as `M-b`, `M-f`, `M-.` work. While a terminal has focus this takes
  precedence over the menu mnemonics (use the mouse or F10 for the menus).
- **Ctrl+C** copies when text is selected, otherwise sends an interrupt.
- **Shift+PageUp / PageDown** scrolls through history.
- **Font size:** **Ctrl+Plus** / **Ctrl+Minus** / **Ctrl+0** zoom the terminal
  text (see *Text size* below).
- Resize the window to resize the remote terminal.

## Text size

JSSH has two independent text sizes.

### Terminal zoom

- **Ctrl+Plus** / **Ctrl+Minus** zoom in and out, **Ctrl+0** restores the
  default, and **Ctrl+mouse wheel** also zooms. The same items are under
  **View → Zoom In / Zoom Out / Reset Zoom**.
- The terminal is re-fitted to the window, so a bigger font means fewer columns
  and rows, and the remote shell is told the new size.
- Zoom applies to the current terminal only and is not saved.

### Control text size (menus, buttons, labels, dialogs)

- Use the **Aa** spinner at the right end of the toolbar (in a detached window
  it sits at the right of the status bar), or **View → Control Text Size →
  Larger / Smaller / Reset**.
- The value is the text size in points, from 8 to 32. **Reset** returns to the
  look and feel's own size. The spinner itself keeps its size so it stays usable
  at any setting.
- The change applies at once to every open window and to dialogs opened later.
  The terminal text is not affected; use the zoom above for that.
- There is deliberately no keyboard shortcut: on Windows, Ctrl+Alt chords are
  AltGr and would clash with typing on non-US keyboard layouts.
- The size is remembered across runs in `~/.jssh/settings.properties`
  (key `ui.font.size`). Delete the key or the file to start from the default
  again.

## Tabs, detach, and clone

- Each connection is a tab. Close a tab with **Ctrl+W**.
- **Detach** (**Ctrl+Shift+D**) moves the current tab into its own window.
- **Clone** (**Ctrl+Shift+C** from the menu) opens a second connection to the
  same server reusing your credentials.

## SFTP file transfer

1. Connect, then click **SFTP** on the toolbar (or **Tools → SFTP Browser**).
2. The left pane is your local machine, the right pane is the server.
3. Double-click folders to navigate; use **ChDir / MkDir / Rename / Delete**.
4. Select files and click **-->** to upload or **<--** to download. Directories
   transfer recursively.

In a detached window you can also toggle an embedded SFTP panel with
**Ctrl+F** (**View → Show SFTP Browser**).

## Port tunnels

Open **Tools → Port Tunnels** on a connected session.

- **Local forward** — listens on your machine and forwards through the server.
  Example: local `8080` → `remote-db:3306`, so `localhost:8080` reaches the
  database via the server.
- **Remote forward** — listens on the server and forwards back to your machine.
  By default the server-side port binds to loopback; tick **Allow external
  connections** only if you want it reachable from other machines (this needs
  `GatewayPorts yes` in the server's `sshd_config`).

Select a tunnel and click **Remove** to stop it.

## X11 forwarding (remote GUI apps)

Run graphical programs from the server on your local display.

1. Make sure a local X server is running:
   - **Linux:** already running.
   - **macOS:** start **XQuartz**.
   - **Windows:** start **VcXsrv** or **Xming** (XLaunch → *Multiple windows* →
     *Start no client*; if you leave authentication on, JSSH uses your
     `~/.Xauthority` cookie, otherwise check *Disable access control*).
2. In the Connect dialog, open the **Terminal** tab and check
   **Enable X11 Forwarding** (display defaults to `localhost:0`).
3. Connect. The server needs `X11Forwarding yes` in `sshd_config`.
4. Run a GUI app on the server, e.g. `xeyes` or `xclock` — it appears on your
   screen.

On Linux and macOS, JSSH connects to the X server's Unix-domain socket just like
`ssh -X`, so no extra TCP setup is needed. X11 must be enabled at connect time
and is not carried into cloned sessions.

## Key manager

**Tools → Key Manager** lets you:

- **Generate** Ed25519, ECDSA, or RSA keys in OpenSSH format (built in — no
  `ssh-keygen` needed; the passphrase never leaves the process).
- **Import** an existing private key into `~/.ssh`.
- **Export public key** to copy into a server's `authorized_keys`.
- View key fingerprints.

## Keyboard shortcuts

| Shortcut       | Action                                |
|----------------|---------------------------------------|
| Ctrl+N         | New connection                        |
| Ctrl+W         | Close tab                             |
| Ctrl+Shift+D   | Detach tab to a window                |
| Ctrl+Shift+C   | Clone session / copy in terminal      |
| Ctrl+Shift+V   | Paste in terminal                     |
| Ctrl+C         | Copy selection / interrupt            |
| Ctrl+Plus      | Zoom in (bigger terminal font)        |
| Ctrl+Minus     | Zoom out (smaller terminal font)      |
| Ctrl+0         | Reset terminal font size              |
| Ctrl+Q         | Exit                                  |

The control text size (menus, buttons, dialogs) has no shortcut; use the **Aa**
spinner or **View → Control Text Size**.

## Troubleshooting

- **Connection timeout** — check host/port, network, and firewall.
- **Authentication failed** — verify username/password, key permissions
  (private key should be `600`), and that your public key is in the server's
  `authorized_keys`.
- **Host key changed warning** — if you expected it (server rebuilt), remove the
  old entry; if not, it could indicate a man-in-the-middle — do not accept.
- **X11: no window appears** — confirm `X11Forwarding yes` on the server, that a
  local X server is running, and that `echo $DISPLAY` in the session is set.
- **Menus and dialogs too small or too large** (e.g. on a high-DPI screen) —
  turn the **Aa** spinner on the toolbar, or **View → Control Text Size →
  Reset** to go back to the default. If the window opens with an odd size,
  remove `ui.font.size` from `~/.jssh/settings.properties`.
