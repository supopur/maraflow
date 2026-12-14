package cz.maramat.comm;

import com.fazecast.jSerialComm .SerialPort;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

// Swappable transport abstraction for MaraProt v1 (USB CDC, TCP/IP, RS-485).
public interface MaraTransport extends Closeable {

    void open() throws IOException;
    boolean isOpen();
    void write(byte[] data) throws IOException;
    int read(byte[] buf, int offset, int len, int timeoutMs) throws IOException;

    // Lists available serial / USB CDC port paths on the host OS.
    static List<String> listSerialPorts() {
        List<String> ports = new ArrayList<>();
        boolean isWindows = System.getProperty("os.name", "").toLowerCase().contains("win");
        try {
            for (SerialPort sp : SerialPort.getCommPorts()) {
                String path = isWindows ? sp.getSystemPortName() : sp.getSystemPortPath();
                if (path != null && !path.isBlank()) {
                    ports.add(path);
                } else if (sp.getSystemPortName() != null && !sp.getSystemPortName().isBlank()) {
                    ports.add(sp.getSystemPortName());
                }
            }
        } catch (Throwable ignored) {
            // Native serial enumeration may fail on restricted Windows hosts; fall back to manual entry
        }
        return ports;
    }

    // USB CDC / RS-485 serial transport backed by jSerialComm.
    final class SerialCdcTransport implements MaraTransport {
        private final String portName;
        private final int baudRate;
        private SerialPort port;

        public SerialCdcTransport(String portName, int baudRate) {
            this.portName = portName;
            this.baudRate = baudRate;
        }

        @Override
        public void open() throws IOException {
            port = SerialPort.getCommPort(portName);
            port.setComPortParameters(baudRate, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 500, 500);
            if (!port.openPort()) {
                throw new IOException("Failed to open serial port: " + portName);
            }
            // Assert DTR/RTS so STM32 USB CDC starts forwarding packets cleanly
            port.setDTR();
            port.setRTS();
            port.flushIOBuffers();
        }

        @Override
        public boolean isOpen() {
            return port != null && port.isOpen();
        }

        @Override
        public void write(byte[] data) throws IOException {
            if (!isOpen()) throw new IOException("Serial port not open");
            int written = port.writeBytes(data, data.length);
            if (written != data.length) {
                throw new IOException("Short serial write: " + written + " / " + data.length);
            }
        }

        @Override
        public int read(byte[] buf, int offset, int len, int timeoutMs) throws IOException {
            if (!isOpen()) throw new IOException("Serial port not open");
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, timeoutMs, 500);
            int n = port.readBytes(buf, len, offset);
            if (n < 0) throw new IOException("Serial read error");
            return n;
        }

        @Override
        public void close() {
            if (port != null && port.isOpen()) {
                port.closePort();
            }
        }
    }

    // TCP/IP transport for Ethernet-connected F407PLC.
    final class TcpTransport implements MaraTransport {
        private final String host;
        private final int port;
        private Socket socket;
        private InputStream in;
        private OutputStream out;

        public TcpTransport(String host, int port) {
            this.host = host;
            this.port = port;
        }

        @Override
        public void open() throws IOException {
            IOException lastErr = null;
            for (int attempt = 0; attempt < 2; attempt++) {
                Socket s = new Socket();
                try {
                    s.connect(new InetSocketAddress(host, port), 4000);
                    s.setTcpNoDelay(true);
                    s.setSoTimeout(1000);
                    socket = s;
                    in = socket.getInputStream();
                    out = socket.getOutputStream();
                    return;
                } catch (java.net.SocketTimeoutException e) {
                    lastErr = e;
                    try { s.close(); } catch (IOException ignored) {}
                } catch (IOException e) {
                    try { s.close(); } catch (IOException ignored) {}
                    throw e;
                }
            }
            throw lastErr;
        }

        @Override
        public boolean isOpen() {
            return socket != null && socket.isConnected() && !socket.isClosed();
        }

        @Override
        public void write(byte[] data) throws IOException {
            if (!isOpen()) throw new IOException("TCP socket not open");
            out.write(data);
            out.flush();
        }

        @Override
        public int read(byte[] buf, int offset, int len, int timeoutMs) throws IOException {
            if (!isOpen()) throw new IOException("TCP socket not open");
            socket.setSoTimeout(timeoutMs);
            try {
                int n = in.read(buf, offset, len);
                if (n < 0) throw new java.io.EOFException("TCP connection closed by peer");
                return n;
            } catch (java.net.SocketTimeoutException e) {
                return 0;
            }
        }

        @Override
        public void close() throws IOException {
            if (socket != null) {
                socket.close();
            }
        }
    }
}
