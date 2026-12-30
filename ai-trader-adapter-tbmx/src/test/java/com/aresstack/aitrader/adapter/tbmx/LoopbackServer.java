package com.aresstack.aitrader.adapter.tbmx;

import org.java_websocket.WebSocket;
import org.java_websocket.server.WebSocketServer;

import java.net.InetSocketAddress;

/**
 * The server on this computer the tests of this module talk to.
 *
 * <p>The library's server can leave an answer lying: its network thread has just found nothing to write, another
 * thread queues the answer and asks for it to be written, and then the network thread goes back to reading only.
 * The client waits in vain for an answer the test has long given. So this server looks again every few milliseconds.
 */
abstract class LoopbackServer extends WebSocketServer {
    private static final long LOOK_AGAIN_MILLIS = 20;

    private volatile boolean stopped;

    LoopbackServer() {
        super(new InetSocketAddress("127.0.0.1", 0));
    }

    @Override public void start() {
        super.start();
        Thread again = new Thread(this::writeWhatWasLeft, "Testserver");
        again.setDaemon(true);
        again.start();
    }

    @Override public void stop(int timeout, String closeMessage) throws InterruptedException {
        try {
            super.stop(timeout, closeMessage);
        } finally {
            stopped = true;
        }
    }

    private void writeWhatWasLeft() {
        try {
            while (!stopped) {
                for (WebSocket connection : getConnections()) if (connection.hasBufferedData()) onWriteDemand(connection);
                Thread.sleep(LOOK_AGAIN_MILLIS);
            }
        } catch (InterruptedException end) {
            Thread.currentThread().interrupt();
        }
    }
}
