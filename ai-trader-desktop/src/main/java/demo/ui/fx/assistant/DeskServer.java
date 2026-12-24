package demo.ui.fx.assistant;

import com.aresstack.aitrader.adapter.mcp.McpDeskServer;
import com.aresstack.aitrader.application.tools.DeskToolbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Starts the MCP server of the desk for a normal run of the application.
 *
 * <p>Switches: {@code -Daitrader.mcp=off} leaves it out, {@code -Daitrader.mcp.port=<n>} moves it
 * from the default port. The token of the address is created once and kept in the data
 * directory, so the address stays the same across restarts and can be entered in an MCP client
 * once; the full address is written to {@code mcp-endpoint.txt} there.
 */
public final class DeskServer {
    /** Set by the program's entry point; tests that assemble the application themselves get no server. */
    public static final String AUTOSTART = "aitrader.mcp.autostart";
    public static final int DEFAULT_PORT = 47821;

    private DeskServer() {
    }

    /** The running server, or null when it is switched off or could not start; the reason goes to stderr. */
    public static AutoCloseable startIfWanted(Path home, DeskToolbox toolbox) {
        if (!Boolean.getBoolean(AUTOSTART) || "off".equalsIgnoreCase(System.getProperty("aitrader.mcp"))) return null;
        int port = Integer.getInteger("aitrader.mcp.port", DEFAULT_PORT);
        try {
            McpDeskServer server = McpDeskServer.start(toolbox, port, token(home.resolve("mcp-token.txt")));
            Path endpoint = home.resolve("mcp-endpoint.txt");
            Files.writeString(endpoint, server.url() + System.lineSeparator(), StandardCharsets.UTF_8);
            // The address itself stays out of the console: it carries the token.
            System.out.println("MCP-Server auf 127.0.0.1:" + port + ", Adresse in " + endpoint);
            return server;
        } catch (IOException | RuntimeException failure) {
            System.err.println("MCP-Server nicht gestartet: " + failure.getMessage());
            return null;
        }
    }

    private static String token(Path file) throws IOException {
        if (Files.exists(file)) {
            String stored = Files.readString(file, StandardCharsets.UTF_8).strip();
            if (stored.matches("[A-Za-z0-9]{16,}")) return stored;
        }
        byte[] random = new byte[24];
        new SecureRandom().nextBytes(random);
        String token = HexFormat.of().formatHex(random);
        Files.createDirectories(file.getParent());
        Files.writeString(file, token + System.lineSeparator(), StandardCharsets.UTF_8);
        return token;
    }
}
