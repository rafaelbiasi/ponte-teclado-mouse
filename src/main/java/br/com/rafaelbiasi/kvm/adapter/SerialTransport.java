package br.com.rafaelbiasi.kvm.adapter;

import br.com.rafaelbiasi.kvm.i18n.Texts;
import com.fazecast.jSerialComm.SerialPort;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;

/** Porta serial com 8 bits de dados, sem paridade, 1 bit de parada e sem controle de fluxo. */
public final class SerialTransport implements Transport {
    /**
     * Sem prazo, a escrita em uma porta Bluetooth de entrada sem aparelho ligado nunca termina, e a
     * busca pararia nela (RF-12). Um quadro leva menos de 0,1 s mesmo a 9600.
     */
    private static final int WRITE_TIMEOUT_MILLIS = 1000;

    private static final int TIMEOUTS =
            SerialPort.TIMEOUT_READ_SEMI_BLOCKING | SerialPort.TIMEOUT_WRITE_BLOCKING;

    private final SerialPort port;
    private final String name;
    private int timeout = 50;

    public SerialTransport(String name, int baud) {
        this.name = name;
        port = SerialPort.getCommPort(name);
        setBaud(baud);
        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
        port.setComPortTimeouts(TIMEOUTS, timeout, WRITE_TIMEOUT_MILLIS);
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

    @Override
    public void setBaud(int baud) {
        port.setComPortParameters(baud, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
    }

    @Override
    public void open() throws IOException {
        if (!port.openPort(0)) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE, Texts.get("serial.unavailable", name));
        }
    }

    @Override
    public void write(byte[] data) throws IOException {
        if (port.writeBytes(data, data.length) != data.length) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE, Texts.get("serial.stopped", name));
        }
    }

    @Override
    public int read(byte[] buffer, int timeoutMillis) throws IOException {
        if (timeoutMillis != timeout) {
            timeout = timeoutMillis;
            port.setComPortTimeouts(TIMEOUTS, timeoutMillis, WRITE_TIMEOUT_MILLIS);
        }
        int n = port.readBytes(buffer, buffer.length);
        if (n < 0) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE, Texts.get("serial.stopped", name));
        }
        return n;
    }

    @Override
    public int poll(byte[] buffer) throws IOException {
        int available = port.bytesAvailable();
        if (available < 0) {
            throw new AdapterException(
                    AdapterException.Cause.NO_RESPONSE, Texts.get("serial.stopped", name));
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
