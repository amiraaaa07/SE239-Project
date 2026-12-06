# Running Battleship

This is a two-player Battleship game that runs over the network. One server handles
everything, and each player connects with their own client. Here's how to get it going.

## What you need
Java (JDK 11 or newer). To check it's installed, run `javac -version` in a terminal.

## Step 1: Compile
Open a terminal in the project folder and run:

```bash
javac *.java
```

## Step 2: Start the server
```bash
java Server
```
You'll see a message saying the server is starting on port 5129. Leave this terminal
open while you play. When you're done, press `Ctrl+C` to stop it.

## Step 3: Start the clients
Open a new terminal for each player (we tested with 3 or 4 at a time) and run this from
the same folder:

```bash
java ClientGUI
```

A window will open. Fill in:
- **Host:** `127.0.0.1` if the server is on your own computer, or the server's IP address if it's on another one
- **Port:** `5129`
- **Username:** anything you like

Then click **Connect**.


## Step 4: Play
- Players are matched up in the order they join: the first two together, then the next two, and so on. If you're the odd one out, you'll wait until someone else joins.
- On your turn, click a square on the **Enemy waters** grid (or type `FIRE B5` in the console client).
- The first player to sink all of the other player's ships wins.
- When the game ends, click **Play again** (or type `PLAY`) to get a new match.

## Handy commands
You can type these into the chat box in the GUI, or straight into the console client.

| Command | What it does |
|---------|--------------|
| `FIRE <A-J><1-10>` | Fire at a square, like `FIRE B5` |
| `CHAT <text>` | Send a message to your opponent (or the lobby) |
| `LIST` or `STATUS` | See who's online and what they're up to |
| `HELP` | Show the list of commands |
| `PLAY` | Look for a new game |
| `quit` | Disconnect |

Want to see how the server handles bad input? In the GUI chat box, type `/raw FIRE Z99`
(or any nonsense) and watch the error come back.

## Playing across different computers
1. On the computer running the server, find its IP address (`ipconfig` on Windows, `ifconfig` or `ip a` on Mac/Linux).
2. On the other computers, type that address into the **Host** box in `ClientGUI`.
3. Everyone needs to be on the same network, and port 5129 has to be allowed through the firewall.

The console client always connects to `127.0.0.1`, so use `ClientGUI` for this.
