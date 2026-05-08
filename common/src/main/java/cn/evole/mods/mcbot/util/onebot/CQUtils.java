package cn.evole.mods.mcbot.util.onebot;

import cn.evole.mods.mcbot.PlatformHelper;
import cn.evole.mods.mcbot.common.config.ModConfig;
import cn.evole.onebot.sdk.entity.ArrayMsg;
import cn.evole.onebot.sdk.event.message.GroupMessageEvent;
import cn.evole.onebot.sdk.event.message.MessageEvent;
import cn.evole.onebot.sdk.util.GsonUtils;
import com.google.gson.reflect.TypeToken;
import lombok.val;
import org.jetbrains.annotations.NotNull;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static cn.evole.mods.mcbot.Constants.LOGGER;
import static cn.evole.mods.mcbot.Constants.cqExecutor;

public class CQUtils {

    public static @NotNull String replace(@NotNull MessageEvent event, long timeout) {
        String back = "";
        val task = new FutureTask<>(() -> doReplace(event));
        try {
            cqExecutor.execute(task);
            back = task.get(timeout, TimeUnit.MILLISECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException | IllegalStateException e) {
            task.cancel(true);
            LOGGER.error(e.getLocalizedMessage());
        }
        return back;
    }

    private static @NotNull String doReplace(MessageEvent event) {
        val stringMsg = event.getMessage();
        val message = new StringBuilder();
        List<ArrayMsg> msg = GsonUtils.fromJson(stringMsg, new TypeToken<List<ArrayMsg>>() {}.getType());
        for (ArrayMsg arrayMsg : msg) {
            try {
                switch (arrayMsg.getType()) {
                    case text -> {
                        message.append(arrayMsg.getData().get("text"));
                    }
                    case image -> {
                        if (ModConfig.get().getCommon().getImageOn().getValue()
                                && PlatformHelper.isModLoaded("chatimage")
                        ) {
                            String imageUrl = arrayMsg.getData().get("url");
                            if (imageUrl != null && !imageUrl.isEmpty()) {
                                imageUrl = imageUrl.replaceAll("&amp;", "&");
                                imageUrl = imageUrl.replaceAll("\\s+", "");
                                imageUrl = imageUrl.replace(",", "%2C");

                                String localUrl = downloadAndCacheImage(imageUrl);

                                if (localUrl != null) {
                                    message.append(String.format("[[CICode,url=%s,name=来自QQ的图片]]", localUrl));
                                } else {
                                    message.append("[图片]");
                                }
                            } else {
                                message.append("[图片]");
                            }
                        } else {
                            message.append("[图片]");
                        }
                    }
                    case mface -> {
                        // 表情商店表情（魔法表情），和图片一样处理
                        if (ModConfig.get().getCommon().getImageOn().getValue()
                                && PlatformHelper.isModLoaded("chatimage")
                        ) {
                            String mfaceUrl = arrayMsg.getData().get("url");
                            if (mfaceUrl != null && !mfaceUrl.isEmpty()) {
                                mfaceUrl = mfaceUrl.replaceAll("&amp;", "&");
                                mfaceUrl = mfaceUrl.replaceAll("\\s+", "");
                                mfaceUrl = mfaceUrl.replace(",", "%2C");

                                String localUrl = downloadAndCacheImage(mfaceUrl);
                                if (localUrl != null) {
                                    message.append(String.format("[[CICode,url=%s,name=%s]]",
                                            localUrl,
                                            arrayMsg.getData().getOrDefault("summary", "表情")
                                    ));
                                } else {
                                    message.append(String.format("[表情:%s]", arrayMsg.getData().getOrDefault("summary", "表情")));
                                }
                            } else {
                                message.append("[表情]");
                            }
                        } else {
                            message.append(String.format("[表情:%s]", arrayMsg.getData().getOrDefault("summary", "表情")));
                        }
                    }
                    case marketface -> {
                        // 商城表情
                        if (ModConfig.get().getCommon().getImageOn().getValue()
                                && PlatformHelper.isModLoaded("chatimage")
                        ) {
                            String marketUrl = arrayMsg.getData().get("url");
                            if (marketUrl != null && !marketUrl.isEmpty()) {
                                marketUrl = marketUrl.replaceAll("&amp;", "&");
                                marketUrl = marketUrl.replaceAll("\\s+", "");
                                marketUrl = marketUrl.replace(",", "%2C");

                                String localUrl = downloadAndCacheImage(marketUrl);
                                if (localUrl != null) {
                                    message.append(String.format("[[CICode,url=%s,name=%s]]",
                                            localUrl,
                                            arrayMsg.getData().getOrDefault("name", "商城表情")
                                    ));
                                } else {
                                    message.append("[商城表情]");
                                }
                            } else {
                                message.append("[商城表情]");
                            }
                        } else {
                            message.append("[商城表情]");
                        }
                    }
                    case face -> {
                        // QQ经典表情，显示表情ID
                        String faceId = arrayMsg.getData().get("id");
                        if (faceId != null) {
                            message.append(String.format("[表情%s]", faceId));
                        } else {
                            message.append("[表情]");
                        }
                    }
                    case at -> {
                        val qq = arrayMsg.getData().get("qq");
                        if (!qq.equalsIgnoreCase("all")) {
                            if (event instanceof GroupMessageEvent groupMessageEvent)
                                message.append(String.format("[@%s]", arrayMsg.getData().get("name")));
                            else message.append("[@]");
                        } else {
                            message.append("[@全体]");
                        }
                    }
                    case reply -> {
                    }
                    default -> message.append("[?]");
                }
            } catch (Exception e) {
                LOGGER.error("[McBot] 处理消息段异常: {}", e.getLocalizedMessage());
            }
        }
        return message.toString();
    }

    /**
     * 下载QQ图片到本地缓存，根据文件头魔术字节判断真实格式，返回 file:/// 路径
     */
    private static String downloadAndCacheImage(String imageUrl) {
        try {
            Path cacheDir = Paths.get("config", "mcbot", "cache", "qq_images");
            if (!Files.exists(cacheDir)) {
                Files.createDirectories(cacheDir);
            }

            String baseName = hashUrl(imageUrl);

            URL url = new URL(imageUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            conn.setRequestProperty("Accept", "image/webp,image/apng,image/*,*/*;q=0.8");

            int responseCode = conn.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                LOGGER.warn("[McBot] 下载QQ图片失败，HTTP: {}", responseCode);
                return null;
            }

            // 先下载到临时文件
            String contentType = conn.getContentType();
            String tmpFileName = baseName + ".tmp";
            Path tmpPath = cacheDir.resolve(tmpFileName);

            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, tmpPath, StandardCopyOption.REPLACE_EXISTING);
            }
            conn.disconnect();

            long fileSize = Files.size(tmpPath);
            if (fileSize == 0) {
                Files.deleteIfExists(tmpPath);
                LOGGER.warn("[McBot] 下载QQ图片失败，文件为空");
                return null;
            }

            // 通过文件头魔术字节判断真实格式（比 Content-Type 更可靠）
            String ext = detectImageFormat(tmpPath);
            if (ext == null) {
                ext = getExtensionFromContentType(contentType);
                LOGGER.warn("[McBot] 文件头无法识别格式，fallback 到 Content-Type: {} -> .{}", contentType, ext);
            }

            String fileName = baseName + "." + ext;
            Path filePath = cacheDir.resolve(fileName);

            // 删除可能存在的旧格式缓存
            Files.deleteIfExists(cacheDir.resolve(baseName + ".jpg"));
            Files.deleteIfExists(cacheDir.resolve(baseName + ".png"));
            Files.deleteIfExists(cacheDir.resolve(baseName + ".gif"));
            Files.deleteIfExists(cacheDir.resolve(baseName + ".webp"));
            Files.deleteIfExists(cacheDir.resolve(baseName + ".bmp"));

            Files.move(tmpPath, filePath, StandardCopyOption.REPLACE_EXISTING);

            LOGGER.info("[McBot] QQ图片已缓存: {} ({} bytes, Content-Type: {}, 实际格式: .{})",
                    filePath.toAbsolutePath(), fileSize, contentType, ext);
            return filePath.toUri().toString();

        } catch (Exception e) {
            LOGGER.error("[McBot] 下载QQ图片异常: {}", e.getLocalizedMessage());
            return null;
        }
    }

    /**
     * 通过读取文件头魔术字节判断图片真实格式
     */
    private static String detectImageFormat(Path filePath) {
        try (InputStream in = Files.newInputStream(filePath)) {
            byte[] header = new byte[12];
            int read = in.read(header);
            if (read < 4) return null;

            // GIF: GIF87a 或 GIF89a
            if (header[0] == 'G' && header[1] == 'I' && header[2] == 'F') {
                return "gif";
            }
            // PNG: 89 50 4E 47
            if (header[0] == (byte) 0x89 && header[1] == (byte) 0x50
                    && header[2] == (byte) 0x4E && header[3] == (byte) 0x47) {
                return "png";
            }
            // JPEG: FF D8 FF
            if (header[0] == (byte) 0xFF && header[1] == (byte) 0xD8
                    && header[2] == (byte) 0xFF) {
                return "jpg";
            }
            // WEBP: RIFF....WEBP
            if (header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && read >= 12 && header[8] == 'W' && header[9] == 'E'
                    && header[10] == 'B' && header[11] == 'P') {
                return "webp";
            }
            // BMP: BM
            if (header[0] == 'B' && header[1] == 'M') {
                return "bmp";
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 根据 HTTP Content-Type 返回对应的文件扩展名（fallback）
     */
    private static String getExtensionFromContentType(String contentType) {
        if (contentType == null) {
            return "jpg";
        }
        String type = contentType.toLowerCase();
        if (type.contains("gif")) {
            return "gif";
        } else if (type.contains("png")) {
            return "png";
        } else if (type.contains("webp")) {
            return "webp";
        } else if (type.contains("bmp")) {
            return "bmp";
        } else {
            return "jpg";
        }
    }

    /**
     * URL 转文件名哈希（SHA-256 前16位）
     */
    private static String hashUrl(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 16);
        } catch (Exception e) {
            return String.valueOf(url.hashCode());
        }
    }
}
