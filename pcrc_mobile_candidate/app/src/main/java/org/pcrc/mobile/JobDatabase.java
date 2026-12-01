package org.pcrc.mobile;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public final class JobDatabase extends SQLiteOpenHelper {
    private static final String NAME = "pcrc_core.db";
    private static final int VERSION = 1;

    public JobDatabase(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE jobs (" +
                "job_id TEXT PRIMARY KEY NOT NULL," +
                "envelope_json TEXT NOT NULL," +
                "state TEXT NOT NULL," +
                "effect_key TEXT UNIQUE NOT NULL," +
                "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX jobs_state_idx ON jobs(state)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Future schema migrations must be additive and versioned.
    }

    public boolean upsert(String jobId, String envelopeJson, String state, String effectKey) {
        ContentValues values = new ContentValues();
        values.put("job_id", jobId);
        values.put("envelope_json", envelopeJson);
        values.put("state", state);
        values.put("effect_key", effectKey);
        values.put("updated_at", System.currentTimeMillis());
        return getWritableDatabase().insertWithOnConflict(
                "jobs", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1;
    }

    public int pendingCount() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM jobs WHERE state IN ('QUEUED','CLAIMED','RUNNING','VERIFYING')", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public void markState(String jobId, String state) {
        ContentValues values = new ContentValues();
        values.put("state", state);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("jobs", values, "job_id=?", new String[]{jobId});
    }
}
