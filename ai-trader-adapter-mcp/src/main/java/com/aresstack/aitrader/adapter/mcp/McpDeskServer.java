package com.aresstack.aitrader.adapter.mcp;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolSchema;
import org.noear.solon.Solon;
import org.noear.solon.ai.chat.content.ImageBlock;
import org.noear.solon.ai.chat.tool.FunctionToolDesc;
import org.noear.solon.ai.chat.tool.ToolResult;
import org.noear.solon.ai.mcp.server.McpServerEndpointProvider;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;

/**
 * Offers the desk's tools as a streamable-HTTP MCP server, so an agent outside the application
 * can see and operate the desk through exactly the tools the application registered.
 *
 * <p>The server listens on 127.0.0.1 only. Its path ends in a token that the caller has to know,
 * so another local program or a web page cannot reach the tools by guessing the port.
 *
 * <p>Solon is process-wide: one server per JVM. Stopping it and starting another in the same JVM
 * is unreliable (found in AskAI), so the server is started once and closed when the application
 * ends.
 */
public final class McpDeskServer implements AutoCloseable {
    private static final Object LOCK = new Object();
    private static boolean started;

    private final McpServerEndpointProvider endpoint;
    private final String url;

    private McpDeskServer(McpServerEndpointProvider endpoint, String url) {
        this.endpoint = endpoint;
        this.url = url;
    }

    /**
     * Starts the server with the tools the toolbox holds at this moment.
     *
     * @param port  loopback port to listen on
     * @param token path secret, letters and digits only
     * @throws IllegalStateException when the port is taken or a server already runs in this JVM
     */
    public static McpDeskServer start(DeskToolbox toolbox, int port, String token) {
        Objects.requireNonNull(toolbox, "toolbox");
        if (token == null || !token.matches("[A-Za-z0-9]{16,}")) {
            throw new IllegalArgumentException("The token needs at least 16 letters or digits");
        }
        synchronized (LOCK) {
            if (started) throw new IllegalStateException("The MCP server already runs in this JVM");
            requireFree(port);
            try {
                Solon.start(McpDeskServer.class, new String[] {"--server.host=127.0.0.1", "--server.port=" + port});
            } catch (Throwable failure) {
                throw new IllegalStateException("The MCP server could not listen on 127.0.0.1:" + port + ": " + failure, failure);
            }
            started = true;
        }
        String path = "/mcp/" + token;
        McpServerEndpointProvider endpoint = McpServerEndpointProvider.builder()
                .name("aitrader")
                .version("1.0")
                .channel("streamable")
                .mcpEndpoint(path)
                .build();
        // Attach the route to the running Solon app.
        endpoint.postStart();
        for (DeskTool tool : toolbox.tools()) endpoint.addTool(describe(tool));
        return new McpDeskServer(endpoint, "http://127.0.0.1:" + port + path);
    }

    /** Solon ends the whole program when it cannot listen, for example at a second start; so that is found out before. */
    static void requireFree(int port) {
        try (ServerSocket probe = new ServerSocket()) {
            probe.bind(new InetSocketAddress("127.0.0.1", port));
        } catch (IOException taken) {
            throw new IllegalStateException("The MCP server could not listen on 127.0.0.1:" + port + ": " + taken.getMessage(), taken);
        }
    }

    /** The address an MCP client connects to; it contains the token. */
    public String url() {
        return url;
    }

    private static FunctionToolDesc describe(DeskTool tool) {
        return new FunctionToolDesc(tool.name()).description(tool.description()).inputSchema(ToolSchema.of(tool))
                .doHandle(arguments -> convert(tool.handler().call(arguments == null ? Map.of() : arguments)));
    }

    private static Object convert(DeskToolResult result) {
        return switch (result) {
            case DeskToolResult.Text text -> text.text();
            case DeskToolResult.Picture picture -> {
                ToolResult content = new ToolResult();
                if (!picture.caption().isBlank()) content.addText(picture.caption());
                content.addBlock(ImageBlock.ofBase64(picture.png(), "image/png"));
                yield content;
            }
        };
    }

    /**
     * Stops the endpoint, the Solon app and its worker threads. The workers are not daemon
     * threads and Solon's own stop leaves them parked, which would keep the application's process
     * alive after its window closed; they are only reachable through the plugin's private fields.
     */
    @Override public void close() {
        try {
            endpoint.stop();
        } catch (RuntimeException ignored) {
            // The application is ending either way.
        }
        ExecutorService workers = workerPool();
        try {
            Solon.stopBlock(false, 0);
        } catch (Throwable ignored) {
            // Best effort on the way out.
        }
        if (workers != null) workers.shutdownNow();
    }

    private static ExecutorService workerPool() {
        try {
            if (Solon.app() == null) return null;
            for (org.noear.solon.core.PluginEntity entry : Solon.cfg().plugs()) {
                org.noear.solon.core.Plugin plugin = entry.getPlugin();
                if (plugin == null || !plugin.getClass().getName().endsWith(".JdkHttpPlugin")) continue;
                Field serverField = plugin.getClass().getDeclaredField("_server");
                serverField.setAccessible(true);
                Object server = serverField.get(plugin);
                if (server == null) return null;
                Field executorField = server.getClass().getDeclaredField("executor");
                executorField.setAccessible(true);
                return executorField.get(server) instanceof ExecutorService executor ? executor : null;
            }
        } catch (Throwable ignored) {
            // A changed library layout only means there is nothing extra to stop.
        }
        return null;
    }
}
