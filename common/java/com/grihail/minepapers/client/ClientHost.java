package com.grihail.minepapers.client;

import java.io.File;

import javax.imageio.spi.IIORegistry;
import javax.imageio.spi.ImageReaderSpi;

import org.apache.logging.log4j.LogManager;

/** Всё, что общему клиентскому коду (PictureManager, ImageSync, ImageStylizer) нужно от версии игры. Версия ставит свою реализацию через install() при запуске клиента. */
public abstract class ClientHost {

    /** Spi читателя WebP в jar мода. Сборка ужимает TwelveMonkeys ProGuard и даёт этому классу постоянное имя (common/proguard/webp.map). */
    private static final String WEBP_READER = "com.grihail.minepapers.lib.WebPImageReaderSpi";

    private static volatile ClientHost current;

    public static void install(ClientHost host) {
        current = host;
        registerWebP();
    }

    /** WebP в ImageIO нет — читатель TwelveMonkeys лежит в jar мода. Регистрируем вручную: загрузчик модов не даёт ImageIO найти его через META-INF/services. */
    private static void registerWebP() {
        try {
            ImageReaderSpi spi = (ImageReaderSpi) Class.forName(WEBP_READER).getDeclaredConstructor().newInstance();
            IIORegistry.getDefaultInstance().registerServiceProvider(spi, ImageReaderSpi.class);
        } catch (Throwable e) {
            LogManager.getLogger("minepapers").warn("WebP не поддерживается: " + e);
        }
    }

    static ClientHost get() {
        return current;
    }

    /** Папка игры (.minecraft): в ней кэш картинок с сервера. */
    public abstract File gameDir();

    /** Папка с локальными картинками: config/minepapers. */
    public abstract File picturesDir();

    /** "MinePapersOnline/версия" — для запросов в интернет. */
    public abstract String userAgent();

    /** Базовые цвета карт (RGB) без "прозрачного" цвета воздуха. В разных версиях игры их разное число. */
    public abstract int[] mapColors();

    /** Игрок в мире и соединение с сервером есть. */
    public abstract boolean isConnected();

    /** Сервер запущен в этом клиенте (одиночная игра или открытая в LAN). */
    public abstract boolean isSingleplayerHost();

    /** Мир, в котором сейчас клиент: папка одиночного мира (и открытого в LAN) или адрес сервера. По нему делится кэш кадров картин (Covers). */
    public abstract String worldId();

    /** Игра на паузе (меню Esc в одиночной игре): мир стоит, сущности не тикают. */
    public abstract boolean isPaused();

    /** Загрузить кадр в видеопамять. @param argb пиксели ARGB, строки сверху вниз @return ссылка на текстуру — у каждой версии своя (её понимает только рендер версии) */
    public abstract Object uploadTexture(int[] argb, int width, int height);

    public abstract void releaseTexture(Object texture);

    /** Пакет "у меня есть эти картинки для картины target" (PictureTarget). */
    public abstract void sendOffer(int target, String origin, byte[] hashes);

    /** Пакет "пришли мне эти картинки". */
    public abstract void sendRequest(byte[] hashes);

    /** Кусок выкладываемой картинки: data — байты с offset по offset + data.length из total. */
    public abstract void sendUpload(byte[] hash, int total, int offset, byte[] data);

    /** Пакет "сохранить рисунок картины target": drawing — SHA-1 документа и запечённой картинки (40 байт) или пусто — убрать рисунок. Рисунок есть не во всех версиях: по умолчанию ничего не делает. */
    public void sendDrawing(int target, byte[] drawing) {
    }
}
