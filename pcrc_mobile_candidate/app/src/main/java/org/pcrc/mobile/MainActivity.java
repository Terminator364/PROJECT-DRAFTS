package org.pcrc.mobile;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public final class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView view = new TextView(this);
        view.setText("PCRC Mobile candidate\\n\\n"
                + "Transport: durable-envelope candidate\\n"
                + "Workers: 2\\n"
                + "Admission: 100 queued requests\\n"
                + "Memory: stop <100 MiB, wait <200 MiB, resume at 250 MiB\\n"
                + "Status: LAB ONLY / NOT PRODUCTION");
        view.setPadding(32, 32, 32, 32);
        setContentView(view);
    }
}
