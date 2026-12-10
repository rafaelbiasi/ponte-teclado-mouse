package br.com.rafaelbiasi.kvm.adapter;

import com.fazecast.jSerialComm.SerialPort;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;

/** Porta serial com 8 bits de dados, sem paridade, 1 bit de parada e sem controle de fluxo. */
public final class SerialTransport implements Transport {
    private final SerialPort port;
    private final String name;
    private int timeout = -1;

    public SerialTransport(String name, int baud) {
        this.name = name;
        port = SerialPort.getCommPort(name);
        setBaud(baud);
        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
    }

    /** Portas existentes, em ordem numérica. Lê o registro do Windows, sem abrir nenhuma. */
    public static List<String> available() {
        try {
            return Advapi32Util.registryGetValues(
                            WinReg.HKEY_LOCAL_MACHINE, "HARDWARE\\DEVICEMAP\\SERIALCOMM")
                    .values()
                    .stream()
                    .map(String::valueOf)
                    .distinct()
                    .sorted(Comparator.comparingInt(String::length).thenComparing(s -> s))
                    .toList();
        } catch (RuntimeException e) {
            return List.of(); // a chave não existe quando não há portas
        }
    }

    public void setBaud(int baud) {
        port.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
    }

    @Override
    public void open() throws IOException {
        if (!port.openPort(0)) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE,
                    "A porta " + name + " não existe ou está em uso.");
        }
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (port.writeBytes(data, data.length) != data.length) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE,
                    "A porta " + name + " deixou de funcionar.");
        }
    }

    @Override
    public int read(byte[] buffer, int timeoutMillis) throws IOException {
        if (timeoutMillis != timeout) {
            timeout = timeoutMillis;
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, timeoutMillis, 0);
        }
        int n = port.readBytes(buffer, buffer.length);
        if (n < 0) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE,
                    "A porta " + name + " deixou de funcionar.");
        }
        return n;
    }

    @Override
    public int poll(byte[] buffer) throws IOException {
        int available = port.bytesAvailable();
        if (available < 0) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE,
                    "A porta " + name + " deixou de funcionar.");
        }
        return available == 0 ? 0 : read(buffer, timeout > 0 ? timeout : 50);
    }

    @Override
    public void discardInput() {
        port.flushIOBuffers();
    }

    @Override
    public void close() {
        port.closePort();
    }
}
