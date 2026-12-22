package io.github.arielne.alp.notification;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Máy chủ SMTP giả chạy ngay trong test, để JavaMailSender thật nói chuyện qua mạng và ném đúng loại lỗi của thư viện
 * mail. Mọi lệnh đều được trả "250 OK", trừ câu trả lời đặt riêng cho MAIL FROM (người gửi) và RCPT TO (người nhận).
 * silent() là máy chủ nhận kết nối rồi không nói gì, như khi máy chủ mail bị treo.
 */
final class FakeSmtpServer implements AutoCloseable {

    private static final String OK = "250 OK";

    private final ServerSocket serverSocket;
    private final String senderReply;
    private final String recipientReply;
    private final boolean silent;

    private FakeSmtpServer(String senderReply, String recipientReply, boolean silent) throws IOException {
        this.senderReply = senderReply;
        this.recipientReply = recipientReply;
        this.silent = silent;
        // Cổng 0: hệ điều hành chọn một cổng đang trống.
        this.serverSocket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(this::serve, "fake-smtp");
        thread.setDaemon(true);
        thread.start();
    }

    static FakeSmtpServer accepting() throws IOException {
        return new FakeSmtpServer(OK, OK, false);
    }

    static FakeSmtpServer refusingRecipient(String reply) throws IOException {
        return new FakeSmtpServer(OK, reply, false);
    }

    static FakeSmtpServer refusingSender(String reply) throws IOException {
        return new FakeSmtpServer(reply, OK, false);
    }

    static FakeSmtpServer silent() throws IOException {
        return new FakeSmtpServer(OK, OK, true);
    }

    String host() {
        return serverSocket.getInetAddress().getHostAddress();
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
    }

    private void serve() {
        while (!serverSocket.isClosed()) {
            try (Socket client = serverSocket.accept()) {
                if (silent) {
                    // Chờ tới khi bên gửi tự đóng kết nối, không gửi câu chào.
                    client.getInputStream().read();
                } else {
                    talk(client);
                }
            } catch (IOException exception) {
                // close() đóng serverSocket, hoặc bên gửi ngắt kết nối giữa chừng: chờ kết nối sau hoặc dừng.
            }
        }
    }

    private void talk(Socket client) throws IOException {
        BufferedReader commands = new BufferedReader(
                new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1));
        OutputStream output = client.getOutputStream();
        reply(output, "220 fake");
        boolean readingBody = false;
        String line = commands.readLine();
        while (line != null) {
            if (readingBody) {
                // Dòng chỉ có dấu chấm là hết nội dung mail.
                if (".".equals(line)) {
                    readingBody = false;
                    reply(output, OK);
                }
            } else if (line.startsWith("DATA")) {
                readingBody = true;
                reply(output, "354 Go ahead");
            } else if (line.startsWith("MAIL FROM")) {
                reply(output, senderReply);
            } else if (line.startsWith("RCPT TO")) {
                reply(output, recipientReply);
            } else if (line.startsWith("QUIT")) {
                reply(output, "221 Bye");
                return;
            } else {
                reply(output, OK);
            }
            line = commands.readLine();
        }
    }

    private void reply(OutputStream output, String text) throws IOException {
        output.write((text + "\r\n").getBytes(StandardCharsets.US_ASCII));
        output.flush();
    }
}
