package bdsm.automation.infrastructure.adapters.system;

import bdsm.automation.architecture.model.CommandResult;
import bdsm.automation.architecture.ports.OperatingSystem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

abstract class JvmOperatingSystem implements OperatingSystem {

    @Override
    public String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }

    @Override
    public CommandResult run(List<String> command, Path directory, Duration timeout) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int exitCode = run(command, directory, timeout, output);
        return new CommandResult(exitCode, output.toString(StandardCharsets.UTF_8));
    }

    @Override
    public int run(List<String> command, Path directory, Duration timeout, OutputStream output) {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        if (directory != null) builder.directory(directory.toFile());
        try {
            Process process = builder.start();
            Thread reader = new Thread(() -> copy(process, output));
            reader.start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                reader.join(1000);
                write(output, "\nTimed out after " + timeout.toSeconds() + " s\n");
                return 124;
            }
            reader.join();
            return process.exitValue();
        } catch (IOException e) {
            write(output, "Could not run " + command.get(0) + ": " + e.getMessage() + "\n");
            return 127;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            write(output, "Interrupted\n");
            return 130;
        }
    }

    @Override
    public Optional<String> address(String prefix) {
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) continue;
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.getHostAddress().startsWith(prefix)) {
                        return Optional.of(address.getHostAddress());
                    }
                }
            }
            return Optional.empty();
        } catch (SocketException e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean isPortOpen(String host, int port, Duration timeout) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), (int) timeout.toMillis());
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void copy(Process process, OutputStream output) {
        try (InputStream input = process.getInputStream()) {
            input.transferTo(output);
        } catch (IOException e) {
            process.destroyForcibly();
        }
    }

    private static void write(OutputStream output, String text) {
        try {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
