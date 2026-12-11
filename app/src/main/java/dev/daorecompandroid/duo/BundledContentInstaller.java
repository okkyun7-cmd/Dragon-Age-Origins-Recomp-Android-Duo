package dev.daorecompandroid.duo;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Installs optional locally-bundled assets (gamecode, title update, localization mod)
 * into app storage on startup. Clean no-op when the optional asset manifests are absent.
 */
final class BundledContentInstaller {
    private static final String TAG = "WardenBundled";
    private static final String GAMECODE_DIR = "bundled_gamecode";
    private static final String TU_DIR = "bundled_tu";
    private static final String KOREAN_MOD_DIR = "korean_mod";
    private static final String KOREAN_MOD_FOLDER = "Korean_Patch";

    private BundledContentInstaller() {
    }

    static void installIfPresent(Context context) {
        installBundledGameCode(context);
        installBundledTitleUpdate(context);
        installBundledKoreanMod(context);
    }

    private static void installBundledGameCode(Context context) {
        AssetManager assets = context.getAssets();
        String manifest = readAssetText(assets, GAMECODE_DIR + "/manifest.txt");
        if (manifest == null) {
            return;
        }
        File targetDir = GameCode.dir(context);
        if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
            Log.w(TAG, "could not create " + targetDir);
            return;
        }
        for (String line : manifest.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int eq = trimmed.lastIndexOf('=');
            if (eq <= 0) {
                continue;
            }
            String relPath = trimmed.substring(0, eq).trim();
            long expectedSize = parseSize(trimmed.substring(eq + 1).trim());
            File dest = new File(targetDir, relPath);
            boolean readOnly = "libdaogame.so".equals(relPath);
            if (dest.isFile() && expectedSize > 0 && dest.length() == expectedSize) {
                if (readOnly && dest.canWrite()) {
                    dest.setReadOnly();
                }
                continue;
            }
            if (copyAssetFile(assets, GAMECODE_DIR + "/" + relPath, dest, readOnly)) {
                Log.i(TAG, "installed bundled gamecode: " + relPath + " (" + dest.length() + " B)");
            }
        }
    }

    private static void installBundledTitleUpdate(Context context) {
        AssetManager assets = context.getAssets();
        String manifest = readAssetText(assets, TU_DIR + "/manifest.txt");
        if (manifest == null) {
            return;
        }
        File targetDir = context.getExternalFilesDir(null);
        if (targetDir == null) {
            return;
        }
        if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
            Log.w(TAG, "could not create " + targetDir);
            return;
        }
        for (String line : manifest.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int eq = trimmed.lastIndexOf('=');
            if (eq <= 0) {
                continue;
            }
            String relPath = trimmed.substring(0, eq).trim();
            long expectedSize = parseSize(trimmed.substring(eq + 1).trim());
            File dest = new File(targetDir, relPath);
            if (dest.isFile() && expectedSize > 0 && dest.length() == expectedSize) {
                continue;
            }
            if (copyAssetFile(assets, TU_DIR + "/" + relPath, dest, false)) {
                Log.i(TAG, "installed bundled title update: " + relPath + " (" + dest.length() + " B)");
            }
        }
    }

    private static void installBundledKoreanMod(Context context) {
        AssetManager assets = context.getAssets();
        String manifest = readAssetText(assets, KOREAN_MOD_DIR + "/manifest.txt");
        if (manifest == null) {
            return;
        }
        File modDir = new File(Mods.root(context), KOREAN_MOD_FOLDER);
        if (!modDir.isDirectory() && !modDir.mkdirs()) {
            Log.w(TAG, "could not create " + modDir);
            return;
        }
        boolean changed = false;
        for (String line : manifest.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int eq = trimmed.lastIndexOf('=');
            if (eq <= 0) {
                continue;
            }
            String relPath = trimmed.substring(0, eq).trim();
            long expectedSize = parseSize(trimmed.substring(eq + 1).trim());
            File dest = new File(modDir, relPath);
            if (dest.isFile() && expectedSize > 0 && dest.length() == expectedSize) {
                continue;
            }
            if (copyAssetFile(assets, KOREAN_MOD_DIR + "/" + relPath, dest, false)) {
                changed = true;
                Log.i(TAG, "installed bundled korean mod file: " + relPath + " (" + dest.length() + " B)");
            }
        }
        File toml = new File(modDir, "mod.toml");
        if (!toml.isFile()) {
            try (OutputStream out = new FileOutputStream(toml)) {
                out.write("name = \"Korean Patch\"\n".getBytes(StandardCharsets.UTF_8));
                changed = true;
            } catch (IOException e) {
                Log.w(TAG, "could not write " + toml, e);
            }
        }
        File enabledFile = new File(context.getFilesDir(), "mods-enabled.txt");
        if (changed || !enabledFile.isFile()) {
            try {
                List<Mods.Mod> mods = Mods.scan(context);
                Mods.save(context, mods);
                Log.i(TAG, "enabled bundled korean mod via Mods.save (" + mods.size() + " mods)");
            } catch (Exception e) {
                Log.w(TAG, "could not save mods list", e);
            }
        }
    }

    private static String readAssetText(AssetManager assets, String assetPath) {
        try (InputStream in = assets.open(assetPath);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean copyAssetFile(AssetManager assets, String assetPath,
                                         File dest, boolean readOnly) {
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            Log.w(TAG, "could not create parent " + parent);
            return false;
        }
        File part = new File(dest.getPath() + ".part");
        if (part.exists()) {
            part.setWritable(true);
            part.delete();
        }
        try (InputStream in = assets.open(assetPath);
             OutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } catch (IOException e) {
            Log.e(TAG, "failed to copy asset " + assetPath + " -> " + dest, e);
            part.delete();
            return false;
        }
        if (readOnly) {
            part.setReadOnly();
        }
        if (dest.exists()) {
            dest.setWritable(true);
            dest.delete();
        }
        if (!part.renameTo(dest)) {
            Log.e(TAG, "failed to rename " + part + " -> " + dest);
            part.setWritable(true);
            part.delete();
            return false;
        }
        return true;
    }

    private static long parseSize(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }
}
