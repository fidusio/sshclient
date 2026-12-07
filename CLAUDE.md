# CLAUDE.md

Guidance for AI assistants working in this repository.

## What this is

JSSH — a Swing GUI SSH client built on Apache MINA SSHD. Single Maven module,
~9k lines of Java. GUI app (no server component). Entry point:
`io.xlogistx.jssh.JSSHMain` — `main` for the standalone program, and the static
`JSSHMain.open()` / `open(host, port[, user])` / `close()` for launching it from
another application, plus `JSSHMain.controller()` for driving it from there
(see "Standalone vs. embedded" below).

## Build, run, test

```bash
mvn -o clean package        # builds target/jssh.jar (fat jar via assembly)
                            # and target/jssh-<version>.jar (plain jar)
java -jar target/jssh.jar   # run the GUI
mvn -o clean test-compile   # compile main + tests (the reliable offline check)
```

- **Java level:** compiled with `--release 25`, set via `<jdk.version>25</jdk.version>`
  in this module's `pom.xml` (overriding the parent's `8`). The app requires
  Java 25+ to run. The bump from 8 was needed for `java.net.UnixDomainSocketAddress`
  (X11 forwarding to the local X server socket). Modern APIs are fine.
- **Parent POM:** `io.xlogistx:xlogistx-mvn:1.0.0-SNAPSHOT` supplies most
  dependency versions (`${apache-ssh.version}`, `${bc.version}`,
  `${zoxweb-core.version}`, `${commonmark.version}`, plugin versions). The
  project can't build without it installed in the local repo. The local repo is
  `D:/dev/data/java/.m2/repository` (set in `~/.m2/settings.xml`), not `~/.m2`.
- **Offline/CI note:** network access to Maven Central may be cert-blocked.
  Prefer `mvn -o`. A first build that needs a not-yet-cached dependency must run
  on a networked machine.
- **Artifacts:** `mvn install` installs the plain `jssh-<version>.jar` (~190 kB),
  which is what dependent projects get. The fat `target/jssh.jar` (dependencies
  nested under `lib/`) is for standalone use only; the assembly execution has
  `<attach>false</attach>` so it does not replace the main artifact. Don't
  remove that, or the 30 MB fat jar gets installed as `jssh-<version>.jar`.
- **Tests (JUnit 5, ~140 of them) — `mvn test` does NOT work offline:** the
  parent sets `skipTests=true` (this module overrides it to `false`), but the
  surefire JUnit Platform provider (`surefire-junit-platform`) is not in the
  offline repo, so `mvn -o test` fails at the surefire step even though
  compilation succeeded. Run the suite through the JUnit Platform launcher
  instead: compile with `mvn -o -q test-compile`, get the classpath with
  `mvn -o -q dependency:build-classpath -Dmdep.outputFile=cp.txt -Dmdep.includeScope=test`,
  add `target/classes;target/test-classes` and the
  `org/junit/platform/junit-platform-launcher/<junit version>` jar from the local
  repo (match the `junit-platform-*` version in the generated classpath; 6.1.3
  at the time of writing),
  and run a tiny `main` that uses `LauncherFactory.create().execute(...)` with
  `selectPackage("io.xlogistx.jssh")` and a `SummaryGeneratingListener`. Pass
  `-Djava.awt.headless=true -Dfile.encoding=UTF-8`. If you compile outside
  Maven, `src/main/resources/jssh-version.properties` is Maven-filtered
  (`${project.version}` etc.) and `JSSHConst`'s static init throws on the
  raw placeholders — substitute them (or copy `target/classes`).
- All tests are headless; UI classes are exercised only via package-private
  static helpers (`TerminalPanel.normalizeForPaste`, `metaSequence`,
  `SFTPPanel.FileItem`, `KeyManagerDialog.generateKeyPairFiles`, …). Keep it that
  way: put pure logic in a static/package-private method and test that.
  `JSSHControllerLiveTest` is one of two tests that use the network: it starts
  MINA's own SSH server on loopback (recording shell + SFTP onto a temp folder)
  and drives a real `SSHConnection` through the controller.
  `KeyContentLoginTest` does the same for key login from key content.

## Layout

- `ssh/SSHConnection.java` — MINA client wrapper: connect (timeout excludes time
  spent in the host-key dialog; future is cancelled on timeout), auth (identities
  are removed from the session after `auth().verify()`), shell, SFTP, port
  forwards, host-key verification, X11 setup, host line-ending detection
  (`getHostLineEnding` / `resolvePasteLineEnding`), X11 reachability
  (`isX11Available` checks the socket/TCP port, not just `$DISPLAY`).
- `ssh/x11/` — client-side X11 forwarding (see below).
- `terminal/TerminalPanel.java` — VT100/ANSI parser + renderer (Swing). Pure
  logic is unit-testable headless. Handles UTF-8 decoding with validation,
  16-colour rendering (256/truecolor SGR are mapped to the nearest palette
  entry), scroll regions, bracketed paste (mode 2004), paste line-ending
  normalisation (`LineEnding` enum), AltGr and Alt=Meta keyboard handling.
- `ui/MainFrame.java` — tabs, session lifecycle, detach/clone, Help viewer.
  **Every connect path ends in `MainFrame.attachShell`** (EDT only), which
  builds the `TerminalPanel` and `SessionTab`. Quick connect and clone go
  through `MainFrame.openSession` (network work in `SwingWorker.doInBackground`,
  `attachShell` in `done()`); `ConnectDialog` runs its own `jssh-connect`
  thread (so Cancel can abort it) and calls `attachShell` from `onConnected`.
  `SessionSpec` is the immutable snapshot (creds cloned, term type/size, X11,
  paste line ending) taken on the EDT before any thread starts; `SessionTab` remembers the same settings so clones reproduce them.
- `ui/JSSHFontSize.java` — the control text size of JSSH's windows; one per
  `MainFrame` (see "Standalone vs. embedded").
- `ui/JSSHStatistics.java` + `ui/StatisticsDialog.java` — **Help → Statistics**:
  a read-only, non-modal window refreshed every second, or every 3, 5 or 10
  (the panel's box, 2026-12-05; Swing timer started in
  `addNotify`, stopped in `removeNotify`) with JVM memory, cores and CPU share,
  threads, `TaskUtil` task-processor/scheduler queues, and the open sessions of
  that `MainFrame` (tabs + detached windows). Embedded, the numbers are the
  whole JVM's, host included. **One carrier for all statistics: zoxweb-core's
  `VMInfo`.** The generic part lives in zoxweb-core,
  `org.zoxweb.server.util.AppStatistics`: `runtime()` is
  `RuntimeUtil.vmSnapshot()` with every extra figure added to
  `VMInfo.getProperties()` (`cpu_load`, `cores_in_use`, `thread_count`,
  `uptime_millis`, the nested `task-processor` / `task-scheduler` maps), and
  `rows(VMInfo)` turns it into an `NVPairList` of label/text `NVPair`s.
  `JSSHStatistics` only adds JSSH's two figures (`addSessionCounts` → nested
  `ssh` map) and registers their labels with `AppStatistics.setLabel`. The
  window's rows and
  `SSHClientController.statistics()` (returns that `VMInfo`, with the session
  list under `ssh.sessions`) both read from that object only — a new figure
  goes into the properties, never straight from the JVM into a row.
  **Since 2026-12-05 the window is gui-audio's generic `StatisticsPanel`**
  (`io.xlogistx.gui`, the one no-sneak uses). The panel draws the generic part
  by itself from the `VMInfo`: memory and processor as big figures, the
  Application and Background tasks lists. `StatisticsDialog` is the dialog
  around it and **only adds what is JSSH's own to the object's properties**:
  `add(info, sessions)` (static, no Swing) puts in the SSH connections figure
  (a `NamedValue<String>`, read from the `ssh` map) and the sessions table
  (`sessionRow(...)`, a cell under each column's name; columns Session, Host,
  Port, User, State, Shown in). The words of those are the enum
  `StatisticsDialog.Label` (`GetNameDescriptionDisplay`), found by the panel
  under each entry's name. The `ssh` map itself has no label, so it is not
  shown as a list. The two tables and the split pane are gone; the window is
  980 x 680. The colours come from gui-audio's `UITokens`: its fallbacks
  standalone, the host's theme when embedded.
  `JSSHStatisticsTest.jsshAddsItsFigureAndItsSessionsAfterTheGenericPart`.
  The panel's *Refresh every* box (1, 3, 5 or 10 seconds) sets how often the
  figures are read; JSSH does not remember the pick, it starts at 1 second.
  Needs the gui-audio jar with `StatisticsPanel` installed from io-xlogistx.
- `ui/ConnectDialog.java` — profile editor + connect. Document-modal (blocks
  only its JSSH window, not a host application's windows). Snapshots every Swing
  field into a `SessionSpec` on the EDT; Connect is disabled while in flight;
  Cancel/close aborts the in-flight `SSHConnection` and discards a late success.
- `ui/KeyManagerDialog.java` — generates keys **in-process** (MINA
  `OpenSSHKeyPairResourceWriter` + BouncyCastle; Ed25519/ECDSA/RSA, passphrase
  via `OpenSSHKeyEncryptionContext`, 0600 on POSIX). No `ssh-keygen` dependency.
- `ui/TunnelDialog.java`, `sftp/SFTPPanel.java` — dual-pane SFTP browser. Every
  SFTP call runs in a `SwingWorker` (constructor opens the channel async and
  shows "connecting…"); directories are captured on the EDT and passed to the
  worker. `FileItem` stores the real filename (`realName`) and derives its label
  (`[dir]`, `[@symlinkdir]`, `file (12 kB)`) — never parse the label back.
- `config/` — `JSSHConst` (all constants), `ConnectionConfig`/`ConnectionManager`
  (profiles in `~/.jssh/connections`; malformed numeric fields fall back to
  defaults instead of dropping the profile), `KnownHostsManager`
  (`~/.jssh/known_hosts`, keyed by **(host[:port], keyType)** like OpenSSH —
  a different key *type* is UNKNOWN, not CHANGED; legacy type-less lines still
  load, match any type, and are rewritten on first match).
- `resources/how-to.md` — the in-app user guide. **Help → How to Use JSSH**
  (`MainFrame.showHowTo`) reads it from the classpath, renders Markdown → HTML
  with `org.commonmark:commonmark` **plus the `gfm-tables`, `gfm-strikethrough`
  and `task-list-items` extensions** (they must be registered on both the
  `Parser` and the `HtmlRenderer`, or pipe tables come out as literal `|` text),
  and shows it in a `JEditorPane` dialog. `JEditorPane` is HTML 3.2 / limited
  CSS, so keep the guide simple. `commonmark.version` comes from the parent POM
  (0.30.0 at the time of writing); all four artifacts are in the offline repo.

## Standalone vs. embedded

JSSH runs either as its own program or launched from a host application (the
planned host is NoSneak: double-click a system with SSH open →
`JSSHMain.open(host, port)`). The difference is `MainFrame(boolean standalone)`;
the no-arg constructor is embedded.

- **Exit:** closing the main window calls `MainFrame.shutdown()` — closes tabbed
  sessions, detached/cloned windows and SFTP windows (tracked in
  `childWindows`), disposes the frame. Only standalone follows it with
  `System.exit(0)`. Never add a `System.exit` on any other path. A connect or
  clone that completes after `shutdown()` must close its session (check
  `shutDown`), not open a window.
- **Launcher:** `JSSHMain.open(...)` keeps one embedded `MainFrame` per JVM:
  created if missing or shut down, otherwise reused and brought to front;
  `open(host, port[, user])` then shows the Connect dialog pre-filled
  (`MainFrame.showConnectDialog(host, port, user)`). Callable from any thread
  (it hops to the EDT) and returns immediately.
- **Controller (`control/`):** `SSHClientController` is how the host drives the
  embedded JSSH: `sessions()` / `currentSession()` / session listeners,
  `connect(host, port, subject, password)` and
  `connect(host, port, subject, BytesArray privateKey, passphrase)` (login
  without the Connect dialog, default terminal settings, host-key question
  still asked, failure only in the result — no error box; the result's
  `sessionId()` is the new session; the key content is copied into
  `SessionSpec.keyData` / `SessionTab.keyData` so Clone works and is wiped on
  close like the password — never touch or wipe the host's own arrays),
  `run(sessionId, script)` (typed into the terminal, one Enter per line, never
  a bracketed paste; nothing is returned but "sent"), and
  `install(sessionId, text | BytesArray | InputStream, remotePath, permissions)`
  (SFTP upload to a temp name, chmod, then replace the target; parent folders
  created), and `chooseDirectory(sessionId, startPath, owner)` (opens
  `SFTPPanel.RemoteDirChooser`, the SFTP pane's folder dialog, modal over the
  host's window on a short-lived SFTP channel of that session; the one call
  whose future carries a value: the picked absolute path, `null` on Cancel,
  exceptional on a missing or dead session; it lists folder names and changes
  nothing on the server). The host owns the scripts — JSSH stores none, and there is no
  scripts UI in JSSH. One session per call; results are
  `CompletableFuture<SessionActionResult>` that always complete with a result,
  never exceptionally. The session types (`SessionInfo`, `SessionListener`,
  `SessionActionResult`) come from zoxweb-core `org.zoxweb.shared.session`.
  Obtained from `JSSHMain.controller()` or `ServiceLoader`
  (`META-INF/services/…SSHClientController`); `JSSHController` keeps its state
  static so both give the same view. The embedded `MainFrame` feeds it through
  a `SessionObserver`: **every place that puts a session into a window must
  call `MainFrame.trackSession(tab)`** (`addSession` and the
  `DetachedSessionFrame` constructor do), and a session is reported closed
  when its tab/window closes or its connection drops, once. A standalone frame
  has no observer, so the controller sees nothing there. Shell writes and
  uploads run on the task processor, not the EDT.
- **Control text size:** all size changes go through the frame's
  `JSSHFontSize`. Standalone it is application-wide (`UIFontSize.apply(size)`).
  Embedded it is scoped: `UIFontSize.apply(window, size)` on each registered
  JSSH window only, never the global call, so the host is not resized. Scoped
  scaling only reaches components that exist when it runs, therefore: every
  new JSSH window/dialog must be `register`ed (`registerPacked` for a packed
  dialog), and a window must be `refresh`ed after controls are added to it (new
  tab, SFTP pane). Size controls come from `fontSize.newWidget(window)`.
  `TerminalPanel` is marked `UIFontSize.PINNED` (its font is the terminal zoom).
  Swing-built pop-ups (`JOptionPane`, `JFileChooser`) keep the host's size by
  design. Code outside the `ui` package uses `SFTPPanel.matchTextSize(owner,
  dialog)` for its own dialogs.

## Conventions and gotchas

- **Swing threading:** network/SSH work runs off the EDT (SwingWorker or plain
  threads); any UI update from those must go through `SwingUtilities.invokeLater`
  or the `setStatus` helper. Don't call Swing getters *or* setters from
  background threads — snapshot field values on the EDT first (see `SessionSpec`).
  `attachShell` throws if called off the EDT. Closing a connection also waits
  on MINA: from the EDT use `SSHConnection.closeAsync()` / `disconnectAsync()`
  (and `SSHConnection.runInBackground` for other cleanup such as the SFTP
  channel), not `close()` / `disconnect()`.
- **Which thread runs what (the maintainer's rule, 2026-12-06):** `TaskUtil` is for
  **short tasks that end** (under about 45 to 60 seconds, with a deterministic
  outcome): a connect or a close on the I/O side, incoming data, a script written
  to a shell, a file written over SFTP. The worker is released and reused. Work
  that lasts **for the life of a session or of the application gets a regular
  dedicated thread**, never a pool worker: the shell reader (`jssh-shell-reader`,
  one per session, blocked on a read) and the X11 pump (`x11-forward-N`). A GUI
  action that waits for a result uses a `SwingWorker` (`MainFrame.openSession`,
  every SFTP call, key generation). As audited that day:
  - *On `TaskUtil`:* MINA's I/O and timers; every close (`closeAsync`,
    `disconnectAsync`, the SFTP channel); the controller's Run, Install and
    Install in folder; and, since that day, the Connect dialog's abort on Cancel
    (`closeAsync()`; it was a `jssh-connect-abort` thread).
  - *Left on its own thread on purpose:* the Connect dialog's `jssh-connect`
    thread. It is the caller waiting for the result, and it can wait on the host
    key question with no time limit, so it does not fit the pool.
  - *On the event thread:* typed and pasted keys are written to the shell's
    stream by the terminal's key handlers.
- **Quiet closes use zoxweb's `SharedIOUtil.close`** (2026-12-06), not a
  hand-written try / close / catch. It has two forms, picked by the argument
  count: with **two or more** arguments, or one cast to `AutoCloseable`, it is
  `close(AutoCloseable...)`, which swallows every exception; with **one
  `Closeable`** it is `close(Closeable)`, which catches only `IOException` and
  returns it. Where a `RuntimeException` must not escape, cast:
  `JSSHController.closeQuietly` does, because its caller completes a future
  right after the close.
- **Credentials:** passwords/passphrases are held as `char[]` and wiped on
  session close; convert to `String` only at the MINA auth call, and remove the
  identity from the session afterwards. Don't reintroduce long-lived `String`
  secrets. `ConnectDialog` and `SessionSpec` wipe their own copies.
- **Host key fingerprints:** use `KeyUtils.getFingerPrint(...)` (SSH wire format,
  matches `ssh-keygen -lf`). Do NOT hash `key.getEncoded()` (X.509) — that
  produces fingerprints that don't match OpenSSH.
- **Terminal I/O encoding:** everything sent to the remote goes through
  `TerminalPanel.encodeForRemote` (UTF-8). Never `OutputStream.write(char)` or
  `String.getBytes()` with the platform charset. Incoming bytes are decoded by
  the panel's own UTF-8 state machine; invalid/overlong/surrogate/out-of-range
  sequences become U+FFFD and must never throw (a thrown exception kills the
  EDT runnable and drops the rest of the chunk).
- **Paste:** clipboard line breaks are normalised to one terminator per line
  (`normalizeForPaste`) — the per-profile "Paste newline" setting or, for AUTO,
  `detectHostLineEnding(serverBanner)` (Windows OpenSSH → CR, else LF). When
  the remote app has enabled mode 2004 the paste is wrapped in `ESC[200~ … ESC[201~`.
- **Keyboard:** AltGr is reported as Ctrl+Alt on Windows — `isAltGr(e)` must gate
  every Ctrl+letter branch or non-US layouts break. Alt+printable is Meta
  (`metaSequence` → `ESC`+key) and is consumed, so menu mnemonics don't fire
  while a terminal has focus. Ctrl+C sends SIGINT unless there is a selection
  that has *not* already been auto-copied on mouse release. The Edit menu's
  Copy/Paste items (`MainFrame.addCopyPasteItems`) call
  `TerminalPanel.copySelectionToClipboard` / `pasteFromClipboard`; a focused
  terminal consumes the chords itself, so the menu accelerators never
  double-fire.
- **Blink timer:** `TerminalPanel` starts its `javax.swing.Timer` in `addNotify`
  and stops it in `removeNotify`/`dispose()`; `SessionTab.close()` calls
  `dispose()`. A running Swing timer pins the panel (and 10k scrollback lines).
- **MINA X11 (important):** MINA 2.16 has no client-side X11 forwarding — only the
  server/display-proxy half in `org.apache.sshd.server.x11.*`. The client side is
  hand-built in `ssh/x11/`:
  - `X11ChannelShell` sends `x11-req` inside `doOpenPty()` so it precedes the
    `shell` request (ordering is required for the server to set `$DISPLAY`).
  - `X11ChannelFactory` registers the `x11` channel type on the client.
  - `X11ClientChannel extends AbstractServerChannel` bridges to the local X server.
    **When overriding `doInit`, you MUST call `signalChannelOpenSuccess()` before
    `f.setOpened()`** — otherwise no channel-open confirmation is sent, the server
    never forwards data, and GUI apps connect but show no window (no error). Model
    on MINA's `TcpipServerChannel`. `handleEof` half-closes (shutdownOutput), it
    does not close the socket.
  - Transport: connects to the local X server's **Unix-domain socket** for a local
    display (`/tmp/.X11-unix/X<n>` on Linux; on macOS `$DISPLAY` is a launchd
    *path* like `/private/tmp/com.apple.launchd.XXXX/org.xquartz:0` and the socket
    file really is named `…:0` — `isLocalX11Host`/`x11SocketPathFor` handle the
    `/`-prefixed form), like `ssh -X`, and falls back to TCP `127.0.0.1:6000+n` for
    a remote display host or where no socket exists (Windows/VcXsrv).
  - If no local MIT-MAGIC-COOKIE is found (`XAuthority`), forwarding still starts
    but the X server will reject clients; `SSHConnection.getX11Warning()` carries a
    one-line explanation that `attachShell` prints into the terminal.
- **One shared `SshClient`:** `SSHConnection.SharedClient` is a JVM-wide MINA
  client (one session per `SSHConnection`), started on first use and never
  stopped. Its I/O runs on `TaskUtil.defaultTaskProcessor()` and its timers on
  `TaskUtil.defaultTaskScheduler()` (wrapped so MINA never shuts them down).
  Never put per-connection state on the client: the host-key verifier finds its
  connection through the connect context (`CONNECTION_KEY`), and the X11 bridge
  settings live in a session attribute (`X11_FACTORY_KEY`). `close()` closes the
  session and cancels an in-flight connect; it does not stop the client.
  `TaskUtil` threads are non-daemon, so only `System.exit` (standalone) or the
  host application ends the JVM.
- **Studying MINA internals:** the sources jars are in the local repo
  (`*-sources.jar`); unzip and read them rather than guessing at the API.

## Working style for this repo

- The maintainer runs the GUI/X11 tests manually on Windows with a real server;
  X11 and live-connection behavior can't be verified in the sandbox. State clearly
  what's verified vs. needs a real-world run.
- When an instruction is ambiguous (especially reverts / direction changes),
  confirm intent before editing.
- After nontrivial changes, run `mvn -o clean test-compile` and the JUnit suite
  (see above) before declaring done.
- **Editing tooling gotcha (this environment):** Bash heredocs and inline
  Python/sed one-liners mangle backslash escapes — `\r`, `\n`, `\t`, `\u001b`
  arrive as the literal control characters and produce "unclosed string literal"
  or invisible ESC bytes in Java source. Use the dedicated Read/Edit/Write tools
  for Java edits, or write `(char) 0x1B`, `chr(27)` etc. instead of escapes.
  Several source files have trailing whitespace on blank lines, so exact-match
  edits of multi-line blocks may need whitespace-tolerant matching.
- Parallel agents work fine if each owns a disjoint set of files and **none of
  them runs `mvn`** (concurrent builds collide on `target/`); compile with
  `javac` into per-agent output dirs instead.
