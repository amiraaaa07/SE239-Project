package server;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class Server {
    private static final int PORT = 5129;
    // List to keep track of connected clients
    private static List<ClientHandler> clients = Collections.synchronizedList(new ArrayList<>());

    // Matchmaking queue and a lock protecting game pairing/cleanup
    private static final Object LOCK = new Object();
    private static final LinkedList<ClientHandler> waiting = new LinkedList<>();

    public static void main(String[] args) {
        System.out.println("[Server] Battleship Server starting on port " + PORT + "...");
        
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            int clientCount = 0;
            
            while (true) {
                // Wait for a client to connect
                Socket clientSocket = serverSocket.accept();
                clientCount++;
                System.out.println("[Server] Connection accepted from " + clientSocket.getRemoteSocketAddress());

                // Create a new thread for this client so others don't have to wait
                ClientHandler handler = new ClientHandler(clientSocket, clientCount);
                clients.add(handler);
                new Thread(handler).start();
            }
        } catch (IOException e) {
            System.out.println("[Server] Error: " + e.getMessage());
        }
    }

    // Put a player in the queue, or pair them with the player already waiting
    private static void enqueue(ClientHandler h) {
        synchronized (LOCK) {
            if (h.game != null || waiting.contains(h)) return;
            ClientHandler opp = waiting.poll();
            if (opp == null) {
                waiting.add(h);
                h.send("WAITING Waiting for an opponent...");
            } else {
                startGame(opp, h);
            }
        }
    }

    // Create one BattleshipGame shared by the two paired players
    private static void startGame(ClientHandler a, ClientHandler b) {
        BattleshipGame g = new BattleshipGame();
        a.game = g; a.gamePlayer = 1; a.opponent = b;
        b.game = g; b.gamePlayer = 2; b.opponent = a;
        System.out.println("[Server] Game started: " + a.playerName + " vs " + b.playerName);
        a.send("GAME_START " + b.playerName);
        b.send("GAME_START " + a.playerName);
        a.send("MYBOARD " + g.getOwnBoardString(1));
        b.send("MYBOARD " + g.getOwnBoardString(2));
        a.send("YOUR_TURN");
        b.send("OPPONENT_TURN");
    }

    // Class to handle each client on a separate thread
    private static class ClientHandler implements Runnable {
        private Socket socket;
        private PrintWriter out;
        private BufferedReader in;
        private int playerNumber;
        private String playerName;

        // Game state for this client
        private volatile BattleshipGame game;
        private volatile ClientHandler opponent;
        private volatile int gamePlayer; // 1 or 2 inside the game

        public ClientHandler(Socket socket, int playerNumber) {
            this.socket = socket;
            this.playerNumber = playerNumber;
        }

        @Override
        public void run() {
            try {
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                out = new PrintWriter(socket.getOutputStream(), true);

                // Basic login/join step
                out.println("Welcome to Battleship! Please enter your username to join:");
                playerName = in.readLine();
                
                if (playerName == null || playerName.trim().isEmpty()) {
                    playerName = "Player" + playerNumber;
                }

                // Make sure the username is unique
                synchronized (clients) {
                    for (ClientHandler c : clients) {
                        if (c != this && playerName.equals(c.playerName)) {
                            playerName = playerName + "_" + playerNumber;
                            break;
                        }
                    }
                }

                System.out.println("[Server] " + playerName + " (Client #" + playerNumber + ") has joined the lobby. Total active clients: " + clients.size());
                out.println("LOGIN_SUCCESS: Welcome " + playerName + "! You are connected as Client #" + playerNumber + ".");

                // Tell the player the commands and look for an opponent
                out.println("INFO Commands: FIRE <A-J><1-10> (e.g. FIRE B5), CHAT <text>, LIST, HELP, PLAY (new game), QUIT");
                enqueue(this);

                // Exchange messages
                String message;
                while ((message = in.readLine()) != null) {
                    System.out.println("[" + playerName + "]: " + message);

                    if (message.equalsIgnoreCase("quit")) {
                        out.println("Server received from " + playerName + ": " + message);
                        break;
                    }

                    // Game commands. Anything else falls back to the original echo.
                    if (!handleCommand(message)) {
                        out.println("Server received from " + playerName + ": " + message);
                        out.println("ERROR Unknown command. Type HELP for the list of commands.");
                    }
                }
            } catch (IOException e) {
                System.out.println("[Server] Connection lost with " + (playerName != null ? playerName : "Client #" + playerNumber));
            } finally {
                leaveGame();
                clients.remove(this);
                try {
                    socket.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
                System.out.println("[Server] " + (playerName != null ? playerName : "Client #" + playerNumber) + " disconnected. Active clients: " + clients.size());
            }
        }

        // Thread-safe send
        private synchronized void send(String msg) {
            if (out != null) out.println(msg);
        }

        // Returns true if the message was a recognised command
        private boolean handleCommand(String message) {
            String[] parts = message.trim().split("\\s+", 2);
            String cmd = parts[0].toUpperCase();
            String arg = parts.length > 1 ? parts[1].trim() : "";
            switch (cmd) {
                case "PLAY": enqueue(this); return true;
                case "FIRE": handleFire(arg); return true;
                case "CHAT": handleChat(arg); return true;
                case "LIST":
                case "STATUS": sendStatus(); return true;
                case "HELP":
                case "COMMANDS": sendHelp(); return true;
                default: return false;
            }
        }

        // FIRE B5 -> processAttack(row=1, col=4), then tell both players
        private void handleFire(String arg) {
            BattleshipGame g = game;
            ClientHandler opp = opponent;
            if (g == null || opp == null) {
                send("ERROR You are not in a game. Type PLAY to find an opponent.");
                return;
            }
            Matcher m = Pattern.compile("^([A-Za-z])(\\d{1,3})$").matcher(arg);
            if (!m.matches()) {
                send("{\"status\": \"ERROR\", \"message\": \"Invalid coordinate! Use A-J and 1-10, e.g. FIRE B5\"}");
                return;
            }
            int row = Character.toUpperCase(m.group(1).charAt(0)) - 'A';
            int col = Integer.parseInt(m.group(2)) - 1;

            String result = g.processAttack(gamePlayer, row, col); // original game logic
            send(result);

            Matcher s = Pattern.compile("\"status\":\\s*\"(\\w+)\"").matcher(result);
            String status = s.find() ? s.group(1) : "";

            if (status.equals("HIT") || status.equals("MISS") || status.equals("WIN")) {
                String shot = status.equals("MISS") ? "MISS" : "HIT";
                send("RESULT " + row + " " + col + " " + shot);
                opp.send("INCOMING " + row + " " + col + " " + shot);
                if (status.equals("WIN")) {
                    send("WIN");
                    opp.send("LOSE");
                    System.out.println("[Server] " + playerName + " won against " + opp.playerName);
                    endGame(this, opp);
                } else {
                    send("OPPONENT_TURN");
                    opp.send("YOUR_TURN");
                }
            }
        }

        // Chat goes to opponent (and back to sender) in a game, otherwise to everyone in the lobby
        private void handleChat(String text) {
            if (text.isEmpty()) return;
            String line = "CHAT " + playerName + " " + text;
            ClientHandler opp = opponent;
            if (game != null && opp != null) {
                send(line);
                opp.send(line);
                return;
            }
            List<ClientHandler> copy;
            synchronized (clients) { copy = new ArrayList<>(clients); }
            for (ClientHandler c : copy) {
                if (c.game == null) c.send(line);
            }
        }

        // HELP / COMMANDS - the list of commands
        private void sendHelp() {
            send("HELP Commands:");
            send("HELP   FIRE <A-J><1-10>  fire at a cell, e.g. FIRE B5");
            send("HELP   CHAT <text>       send a chat message");
            send("HELP   LIST / STATUS     show online players and games");
            send("HELP   PLAY              look for a new game (after a game ends)");
            send("HELP   HELP / COMMANDS   show this list");
            send("HELP   QUIT              disconnect");
        }

        // LIST / STATUS - who is online and what each player is doing
        private void sendStatus() {
            List<ClientHandler> snapshot = new ArrayList<>();
            synchronized (clients) {
                for (ClientHandler c : clients) {
                    if (c.playerName != null) snapshot.add(c);
                }
            }
            int playing = 0, waitingCount = 0;
            synchronized (LOCK) {
                for (ClientHandler c : snapshot) {
                    if (c.game != null) playing++;
                    else if (waiting.contains(c)) waitingCount++;
                }
            }
            send("STATUS Online players: " + snapshot.size() + " | Active games: " + (playing / 2)
                    + " | Waiting: " + waitingCount);
            for (ClientHandler c : snapshot) {
                send("STATUS  - " + c.playerName + (c == this ? " (you)" : "") + ": " + c.describe());
            }
        }

        // What this player is currently doing
        private String describe() {
            ClientHandler opp = opponent;
            if (game != null && opp != null) return "playing against " + opp.playerName;
            synchronized (LOCK) {
                if (waiting.contains(this)) return "waiting for an opponent";
            }
            return "in the lobby";
        }

        // Clear game state for both players after a win
        private static void endGame(ClientHandler a, ClientHandler b) {
            synchronized (LOCK) {
                a.game = null; a.opponent = null;
                b.game = null; b.opponent = null;
            }
        }

        // Called when this client disconnects; opponent wins by default
        private void leaveGame() {
            synchronized (LOCK) {
                waiting.remove(this);
                ClientHandler opp = opponent;
                if (game != null && opp != null) {
                    opp.send("OPPONENT_LEFT " + playerName + " disconnected. You win by default!");
                    System.out.println("[Server] " + playerName + " left an active game; " + opp.playerName + " wins by default.");
                    opp.game = null; opp.opponent = null;
                    this.game = null; this.opponent = null;
                }
            }
        }
    }
}
