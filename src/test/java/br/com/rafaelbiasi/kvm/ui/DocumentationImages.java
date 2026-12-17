package br.com.rafaelbiasi.kvm.ui;

import static org.junit.jupiter.api.Assertions.*;

import br.com.rafaelbiasi.kvm.base.Version;
import br.com.rafaelbiasi.kvm.config.Settings;
import br.com.rafaelbiasi.kvm.config.Theme;
import br.com.rafaelbiasi.kvm.core.Box;
import br.com.rafaelbiasi.kvm.core.ControlState;
import br.com.rafaelbiasi.kvm.core.Monitor;
import br.com.rafaelbiasi.kvm.i18n.Language;
import br.com.rafaelbiasi.kvm.i18n.Texts;
import br.com.rafaelbiasi.kvm.local.Application;
import br.com.rafaelbiasi.kvm.remote.RemoteAgent;
import br.com.rafaelbiasi.kvm.remote.RemoteApplication;
import br.com.rafaelbiasi.kvm.windows.WindowsClipboard;
import br.com.rafaelbiasi.kvm.windows.WindowsRemoteDesktop;
import br.com.rafaelbiasi.kvm.windows.WindowsVault;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Refaz as imagens das janelas e dos ícones usadas no README e no LEIAME, em {@code docs/imagens}:
 * os ícones na própria pasta, e as janelas em uma pasta por idioma, como {@code
 * docs/imagens/en-US}. Só roda quando pedida:
 *
 * <pre>mvn test -Dtest=DocumentationImages -Dkvm.capturas=true</pre>
 *
 * <p>Não abre a aplicação: monta só as janelas, com uma pasta de configurações temporária e os
 * valores padrão. Não captura teclado e mouse, não usa a porta nem o adaptador e pode rodar com a
 * Ponte aberta. No papel de computador remoto, uma porta simulada responde que o adaptador não foi
 * encontrado. O Windows desenha cada janela em uma imagem, sem copiar a tela: nada de outras
 * janelas entra nela. As janelas aparecem por alguns segundos. Os textos que as imagens mostram vão
 * para {@code textos.txt}, conferido por {@link DocumentationImagesCurrentTest}.
 */
@EnabledIfSystemProperty(named = "kvm.capturas", matches = "true")
class DocumentationImages {
    /** Abas das configurações, pelo nome do texto, e o arquivo de cada uma. */
    private static final Map<String, String> TABS = new LinkedHashMap<>();

    static {
        TABS.put("connection", "configuracoes-conexao");
        TABS.put("portals", "configuracoes-tela-e-portais");
        TABS.put("input", "configuracoes-mouse-teclado-atalhos");
        TABS.put("jiggler", "configuracoes-movimento-automatico");
        TABS.put("app", "configuracoes-aplicacao");
        TABS.put("channel", "configuracoes-programa-remoto");
        TABS.put("advanced", "configuracoes-avancadas");
    }

    /** Folga abaixo da última linha de cada aba, a mesma das imagens anteriores. */
    private static final int TAB_MARGIN = 6;

    /** Tempo para a janela se desenhar e preencher o registro. */
    private static final long SETTLE_MILLIS = 2500;

    private final Path images = Path.of(System.getProperty("kvm.capturas.pasta", "docs/imagens"));
    private Path output;

    @TempDir Path temporary;

    @Test
    void regenerate() throws Exception {
        if (Version.full().contains(", ")) {
            System.out.println(
                    "Aviso: a versão é "
                            + Version.full()
                            + "; o registro das janelas vai mostrá-la assim. Commite antes, se não"
                            + " quiser isso nas imagens.");
        }
        // Sempre o tema claro, qualquer que seja o modo do Windows; a galeria mostra os demais.
        Appearance.apply(Theme.LIGHT);
        output = images;
        Files.createDirectories(output);
        icons();
        try {
            for (Language language : DocumentationTexts.LANGUAGES) {
                windows(language);
            }
        } finally {
            Texts.use(Language.PT_BR);
        }
    }

    /** As janelas no idioma, montadas depois de ele passar a valer, como ao abrir a aplicação. */
    private void windows(Language language) throws Exception {
        Texts.use(language);
        output = DocumentationTexts.folder(images, language);
        Files.createDirectories(output);
        DocumentationTexts.write(output, language);
        Path local = Files.createDirectories(temporary.resolve(language + "-local"));
        Path remote = Files.createDirectories(temporary.resolve(language + "-remoto"));
        Application app = localApplication(local);
        MainWindow main = onEdt(() -> new MainWindow(app));
        save(capture(main.frame()), "tela-principal");
        for (Map.Entry<String, String> tab : TABS.entrySet()) {
            save(settings(main, app, Texts.get("group." + tab.getKey())), tab.getValue());
        }
        save(gallery(main), "temas");
        RemoteWindow window = onEdt(() -> new RemoteWindow(remoteApplication(remote), false));
        save(capture(window.frame()), "tela-computador-remoto");
        SwingUtilities.invokeAndWait(() -> {
            main.frame().dispose();
            window.frame().dispose();
        });
    }

    // ---------------------------------------------------------------- janelas

    private void icons() throws IOException {
        save(StateIcon.draw(ControlState.DISCONNECTED, false, 64), "icone-desconectado");
        save(StateIcon.draw(ControlState.LOCAL, false, 64), "icone-local");
        save(StateIcon.draw(ControlState.LOCAL, true, 64), "icone-local-armado");
        save(StateIcon.draw(ControlState.REMOTE, false, 64), "icone-remoto");
        save(StateIcon.draw(ControlState.FAILED, false, 64), "icone-falha");
    }

    /**
     * Sem conectar ao iniciar e sem a captura: só o construtor, sem {@code start}. As opções
     * avançadas à vista, para as imagens mostrarem todas as abas e todos os itens (RF-164).
     */
    private Application localApplication(Path local) throws IOException {
        Files.writeString(
                local.resolve("configuracoes.properties"),
                "conectar.ao.iniciar=false\njanela.avancadas=true\n");
        Application app = new Application(local);
        app.controller.monitorsChanged(monitors());
        return app;
    }

    private RemoteApplication remoteApplication(Path remote) {
        Settings settings = new Settings(remote.resolve("configuracoes.properties"));
        RemoteApplication app =
                new RemoteApplication(
                        remote,
                        settings,
                        new AbsentPort(),
                        new WindowsRemoteDesktop(),
                        new WindowsClipboard(),
                        new WindowsVault(remote.resolve(Application.VAULT)),
                        () -> {},
                        d -> {});
        app.start();
        return app;
    }

    /** A aba aberta, com a altura justa para o conteúdo dela e a lista das abas. */
    private BufferedImage settings(MainWindow main, Application app, String tab) throws Exception {
        JDialog dialog =
                onEdt(() -> {
                    JDialog d = new SettingsDialog(main.frame(), app).dialog();
                    JTabbedPane tabs = find(d.getContentPane(), JTabbedPane.class);
                    int index = tabs.indexOfTab(tab);
                    assertTrue(index >= 0, "aba não encontrada: " + tab);
                    tabs.setSelectedIndex(index);
                    // Sem foco, e sem o contorno dele, que mudaria de lugar a cada vez.
                    d.setFocusableWindowState(false);
                    d.addNotify();
                    d.validate();
                    JScrollPane scroll = (JScrollPane) tabs.getSelectedComponent();
                    int content = scroll.getViewport().getView().getPreferredSize().height;
                    int extra = content - scroll.getViewport().getHeight() + TAB_MARGIN;
                    // Nunca abaixo do mínimo da janela, que mantém as abas em uma coluna.
                    d.setSize(
                            d.getWidth(),
                            Math.max(d.getMinimumSize().height, d.getHeight() + extra));
                    d.setLocationRelativeTo(main.frame());
                    return d;
                });
        SwingUtilities.invokeLater(() -> dialog.setVisible(true)); // modal: não volta até fechar
        try {
            return capture(dialog);
        } finally {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    /** Colunas da galeria de temas. */
    private static final int GALLERY_COLUMNS = 3;

    /** Largura de cada janela na galeria. */
    private static final int GALLERY_WIDTH = 420;

    /** A janela principal em cada tema, reduzida, com o nome do tema embaixo (RF-157). */
    private BufferedImage gallery(MainWindow main) throws Exception {
        List<Theme> themes = Arrays.stream(Theme.values()).filter(t -> t != Theme.SYSTEM).toList();
        List<BufferedImage> shots = new ArrayList<>();
        try {
            for (Theme t : themes) {
                SwingUtilities.invokeAndWait(() -> Appearance.apply(t));
                shots.add(shrink(capture(main.frame()), GALLERY_WIDTH));
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> Appearance.apply(Theme.LIGHT));
        }
        int gap = 16;
        int label = 30;
        int cellW = GALLERY_WIDTH;
        int cellH = shots.stream().mapToInt(BufferedImage::getHeight).max().orElse(0) + label;
        int rows = (shots.size() + GALLERY_COLUMNS - 1) / GALLERY_COLUMNS;
        BufferedImage out =
                new BufferedImage(
                        gap + GALLERY_COLUMNS * (cellW + gap),
                        gap + rows * (cellH + gap),
                        BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0xF6F8FA));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setFont(new Font("Segoe UI", Font.BOLD, 15));
        g.setColor(new Color(0x1F2328));
        for (int i = 0; i < shots.size(); i++) {
            int x = gap + (i % GALLERY_COLUMNS) * (cellW + gap);
            int y = gap + (i / GALLERY_COLUMNS) * (cellH + gap);
            g.drawImage(shots.get(i), x, y, null);
            g.drawString(themes.get(i).label(), x, y + shots.get(i).getHeight() + 21);
        }
        g.dispose();
        return out;
    }

    /** Reduz em etapas de metade, para o texto não ficar serrilhado. */
    private static BufferedImage shrink(BufferedImage image, int width) {
        BufferedImage current = image;
        while (current.getWidth() > width) {
            int w = Math.max(width, current.getWidth() / 2);
            int h = (int) Math.round((double) current.getHeight() * w / current.getWidth());
            BufferedImage next = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(current, 0, 0, w, h, null);
            g.dispose();
            current = next;
        }
        return current;
    }

    private static <T extends Component> T find(Container in, Class<T> type) {
        for (Component c : in.getComponents()) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
            if (c instanceof Container k) {
                T found = find(k, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Monitores locais, lidos como a aplicação os lê. */
    private static List<Monitor> monitors() {
        List<Monitor> found = new ArrayList<>();
        User32.INSTANCE.EnumDisplayMonitors(
                null,
                null,
                (handle, dc, rect, data) -> {
                    WinUser.MONITORINFOEX info = new WinUser.MONITORINFOEX();
                    if (User32.INSTANCE.GetMonitorInfo(handle, info).booleanValue()) {
                        var r = info.rcMonitor;
                        found.add(
                                new Monitor(
                                        Native.toString(info.szDevice),
                                        new Box(
                                                r.left,
                                                r.top,
                                                r.right - r.left,
                                                r.bottom - r.top)));
                    }
                    return 1;
                },
                new WinDef.LPARAM(0));
        return found;
    }

    /** Nunca encontra o adaptador, com a mesma mensagem da porta real: nada é aberto. */
    private static final class AbsentPort implements RemoteAgent.Port {
        @Override
        public void open() throws IOException {
            throw new IOException(Texts.get("hid.notFound"));
        }

        @Override
        public byte[] read() throws IOException {
            throw new IOException("adaptador ausente");
        }

        @Override
        public void write(byte[] data) throws IOException {
            throw new IOException("adaptador ausente");
        }

        @Override
        public void close() {}

        @Override
        public String description() {
            return "";
        }
    }

    // ---------------------------------------------------------------- captura

    interface Dwm extends Library {
        Dwm INSTANCE = Native.load("dwmapi", Dwm.class);

        int DWMWA_EXTENDED_FRAME_BOUNDS = 9;

        int DwmGetWindowAttribute(WinDef.HWND window, int attribute, WinDef.RECT rect, int size);
    }

    private static final int WM_NCACTIVATE = 0x0086;
    private static final int PW_RENDERFULLCONTENT = 2;

    /**
     * A janela desenhada por ela mesma, sem as bordas invisíveis de redimensionamento e com a barra
     * de título de uma janela ativa, sem tirar o foco de outra janela.
     */
    private static BufferedImage capture(Window window) throws Exception {
        Thread.sleep(SETTLE_MILLIS);
        WinDef.HWND h = new WinDef.HWND(Native.getWindowPointer(window));
        User32.INSTANCE.SendMessage(h, WM_NCACTIVATE, new WinDef.WPARAM(1), new WinDef.LPARAM(0));
        Thread.sleep(300);

        WinDef.RECT outer = new WinDef.RECT();
        User32.INSTANCE.GetWindowRect(h, outer);
        WinDef.RECT visible = new WinDef.RECT();
        Dwm.INSTANCE.DwmGetWindowAttribute(
                h, Dwm.DWMWA_EXTENDED_FRAME_BOUNDS, visible, visible.size());
        int width = outer.right - outer.left;
        int height = outer.bottom - outer.top;

        WinDef.HDC screen = User32.INSTANCE.GetDC(null);
        WinDef.HDC memory = GDI32.INSTANCE.CreateCompatibleDC(screen);
        WinDef.HBITMAP bitmap = GDI32.INSTANCE.CreateCompatibleBitmap(screen, width, height);
        WinNT.HANDLE previous = GDI32.INSTANCE.SelectObject(memory, bitmap);
        Memory pixels = new Memory((long) width * height * 4);
        try {
            assertTrue(
                    User32.INSTANCE.PrintWindow(h, memory, PW_RENDERFULLCONTENT),
                    "o Windows não desenhou a janela");
            GDI32.INSTANCE.SelectObject(memory, previous);
            WinGDI.BITMAPINFO info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height; // de cima para baixo
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            GDI32.INSTANCE.GetDIBits(
                    screen, bitmap, 0, height, pixels, info, WinGDI.DIB_RGB_COLORS);
        } finally {
            GDI32.INSTANCE.DeleteObject(bitmap);
            GDI32.INSTANCE.DeleteDC(memory);
            User32.INSTANCE.ReleaseDC(null, screen);
        }
        BufferedImage full = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        full.setRGB(0, 0, width, height, pixels.getIntArray(0, width * height), 0, width);

        int w = visible.right - visible.left;
        int hh = visible.bottom - visible.top;
        BufferedImage image = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
        image.createGraphics()
                .drawImage(
                        full.getSubimage(visible.left - outer.left, visible.top - outer.top, w, hh),
                        0,
                        0,
                        null);
        // A borda de 1 pixel, que o Windows só pinta na cor da barra de título se a janela estiver
        // ativa de fato.
        int accent = image.getRGB(w / 2, 2);
        for (int x = 0; x < w; x++) {
            image.setRGB(x, 0, accent);
            image.setRGB(x, hh - 1, accent);
        }
        for (int y = 0; y < hh; y++) {
            image.setRGB(0, y, accent);
            image.setRGB(w - 1, y, accent);
        }
        return image;
    }

    private void save(BufferedImage image, String name) throws IOException {
        Path file = output.resolve(name + ".png");
        ImageIO.write(image, "png", file.toFile());
        System.out.println(file + ": " + image.getWidth() + " × " + image.getHeight());
    }

    private interface Builder<T> {
        T build() throws Exception;
    }

    private static <T> T onEdt(Builder<T> builder) throws Exception {
        Object[] result = new Object[1];
        Exception[] error = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = builder.build();
            } catch (Exception e) {
                error[0] = e;
            }
        });
        if (error[0] != null) {
            throw error[0];
        }
        @SuppressWarnings("unchecked")
        T t = (T) result[0];
        return t;
    }
}
