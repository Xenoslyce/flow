package dev.flowtest.resolver.harness;

import android.app.Activity;
import android.os.Bundle;
import android.view.SurfaceView;

public final class SilentVideoActivity extends Activity {
    private SurfaceView surfaceView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        surfaceView = new SurfaceView(this);
        setContentView(surfaceView);
    }

    public SurfaceView surfaceView() {
        return surfaceView;
    }
}
