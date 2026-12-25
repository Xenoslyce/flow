package dev.flowtest.resolver.harness;

import android.content.res.AssetManager;
import io.github.aedev.flow.data.video.resolution.FixtureSource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class AssetFixtureSource implements FixtureSource {
    private final AssetManager assets;

    public AssetFixtureSource(AssetManager assets) {
        this.assets = assets;
    }

    @Override
    public String readText(String relativePath) {
        if (relativePath.startsWith("/") || relativePath.contains("..")) {
            throw new IllegalArgumentException("unsafe fixture path");
        }
        try (InputStream input = assets.open(relativePath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("fixture asset missing", ex);
        }
    }
}
