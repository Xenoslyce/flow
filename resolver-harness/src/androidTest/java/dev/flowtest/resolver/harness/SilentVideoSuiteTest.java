package dev.flowtest.resolver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.net.Uri;
import android.view.SurfaceHolder;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SilentVideoSuiteTest {
    private static File copyVideoAsset(SilentVideoActivity activity) throws Exception {
        File file = new File(activity.getCacheDir(), "resolver-fixture-clip.mp4");
        try (InputStream in = activity.getAssets().open("media/clip.mp4");
                FileOutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        }
        return file;
    }

    private static void releasePlayer(
            ActivityScenario<SilentVideoActivity> scenario, ExoPlayer[] holder) {
        scenario.onActivity(activity -> {
            ExoPlayer player = holder[0];
            if (player != null) {
                player.clearVideoSurfaceView(activity.surfaceView());
                player.release();
                holder[0] = null;
            }
        });
    }

    @Test
    public void firstFrameAndAdvance() throws Exception {
        try (ActivityScenario<SilentVideoActivity> scenario = ActivityScenario.launch(SilentVideoActivity.class)) {
            CountDownLatch surfaceReady = new CountDownLatch(1);
            CountDownLatch firstFrame = new CountDownLatch(1);
            CountDownLatch failed = new CountDownLatch(1);
            AtomicBoolean timeoutFailure = new AtomicBoolean(false);
            AtomicReference<PlaybackException> error = new AtomicReference<>();
            ExoPlayer[] holder = new ExoPlayer[1];
            try {
                scenario.onActivity(activity -> {
                    try {
                        File media = copyVideoAsset(activity);
                        SurfaceHolder surfaceHolder = activity.surfaceView().getHolder();
                        if (surfaceHolder.getSurface().isValid()) {
                            surfaceReady.countDown();
                        } else {
                            surfaceHolder.addCallback(new SurfaceHolder.Callback() {
                                @Override public void surfaceCreated(SurfaceHolder holder) { surfaceReady.countDown(); }
                                @Override public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) { }
                                @Override public void surfaceDestroyed(SurfaceHolder holder) { }
                            });
                        }
                        TrackSelectionParameters parameters = new TrackSelectionParameters.Builder(activity)
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                                .build();
                        ExoPlayer player = new ExoPlayer.Builder(activity).build();
                        holder[0] = player;
                        player.setTrackSelectionParameters(parameters);
                        player.setVideoSurfaceView(activity.surfaceView());
                        player.addListener(new Player.Listener() {
                            @Override public void onRenderedFirstFrame() {
                                firstFrame.countDown();
                            }
                            @Override public void onPlayerError(PlaybackException e) {
                                error.set(e);
                                failed.countDown();
                            }
                        });
                        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(media)));
                        player.prepare();
                        player.setPlayWhenReady(true);
                    } catch (Exception ex) {
                        error.set(new PlaybackException("fixture setup", ex, PlaybackException.ERROR_CODE_UNSPECIFIED));
                        failed.countDown();
                    }
                });
                assertTrue("surface created", surfaceReady.await(5, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                while (System.nanoTime() < deadline && firstFrame.getCount() > 0 && failed.getCount() > 0) {
                    Thread.sleep(50);
                }
                if (firstFrame.getCount() > 0) timeoutFailure.set(true);
                assertFalse("player error " + error.get(), failed.getCount() == 0 && error.get() != null);
                assertEquals(0L, firstFrame.getCount());
                long advanceDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                long[] position = new long[1];
                while (System.nanoTime() < advanceDeadline && position[0] <= 0) {
                    scenario.onActivity(activity -> {
                        position[0] = holder[0] == null ? 0 : holder[0].getCurrentPosition();
                    });
                    if (position[0] <= 0) Thread.sleep(50);
                }
                assertTrue("bounded advancement", position[0] > 0);
                assertFalse(timeoutFailure.get());
            } finally {
                releasePlayer(scenario, holder);
            }
        }
    }

    @Test
    public void timeoutAndRelease() throws Exception {
        try (ActivityScenario<SilentVideoActivity> scenario = ActivityScenario.launch(SilentVideoActivity.class)) {
            CountDownLatch error = new CountDownLatch(1);
            ExoPlayer[] holder = new ExoPlayer[1];
            try {
                scenario.onActivity(activity -> {
                    File missing = new File(activity.getCacheDir(), "missing-fixture-video.mp4");
                    TrackSelectionParameters parameters = new TrackSelectionParameters.Builder(activity)
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                            .build();
                    ExoPlayer player = new ExoPlayer.Builder(activity).build();
                    holder[0] = player;
                    player.setTrackSelectionParameters(parameters);
                    player.addListener(new Player.Listener() {
                        @Override public void onPlayerError(PlaybackException e) { error.countDown(); }
                    });
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(missing)));
                    player.prepare();
                });
                assertTrue("missing media fails closed", error.await(10, TimeUnit.SECONDS));
            } finally {
                releasePlayer(scenario, holder);
            }
        }
    }
}
