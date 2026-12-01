package org.pcrc.mobile;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

public final class JobDatabase extends SQLiteOpenHelper {
    private static final String NAME = "pcrc_core.db";
    private static final int VERSION = 2;

    public JobDatabase(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE jobs (" +
                "job_id TEXT PRIMARY KEY NOT NULL," +
                "mission_id TEXT NOT NULL DEFAULT ''," +
                "envelope_json TEXT NOT NULL," +
                "state TEXT NOT NULL," +
                "effect_key TEXT UNIQUE NOT NULL," +
                "resource_key TEXT NOT NULL DEFAULT 'device'," +
                "expires_at INTEGER NOT NULL DEFAULT 0," +
                "attempts INTEGER NOT NULL DEFAULT 0," +
                "result_json TEXT," +
                "last_error TEXT," +
                "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX jobs_state_idx ON jobs(state, updated_at)");
        db.execSQL("CREATE INDEX jobs_effect_idx ON jobs(effect_key)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            addColumn(db, "mission_id TEXT NOT NULL DEFAULT ''");
            addColumn(db, "resource_key TEXT NOT NULL DEFAULT 'device'");
            addColumn(db, "expires_at INTEGER NOT NULL DEFAULT 0");
            addColumn(db, "attempts INTEGER NOT NULL DEFAULT 0");
            addColumn(db, "result_json TEXT");
            addColumn(db, "last_error TEXT");
            db.execSQL("CREATE INDEX IF NOT EXISTS jobs_state_idx ON jobs(state, updated_at)");
            db.execSQL("CREATE INDEX IF NOT EXISTS jobs_effect_idx ON jobs(effect_key)");
        }
    }

    private static void addColumn(SQLiteDatabase db, String definition) {
        try {
            db.execSQL("ALTER TABLE jobs ADD COLUMN " + definition);
        } catch (Exception ignored) {
            // Idempotent migration when a partially upgraded database is reopened.
        }
    }

    public boolean upsert(String jobId, String envelopeJson, String state, String effectKey) {
        return upsert(jobId, "", envelopeJson, state, effectKey, "device", 0L);
    }

    public synchronized boolean upsert(String jobId, String missionId, String envelopeJson,
                                       String state, String effectKey, String resourceKey,
                                       long expiresAt) {
        if (jobId == null || jobId.isEmpty() || envelopeJson == null
                || effectKey == null || effectKey.isEmpty()) return false;
        ContentValues values = new ContentValues();
        values.put("job_id", jobId);
        values.put("mission_id", missionId == null ? "" : missionId);
        values.put("envelope_json", envelopeJson);
        values.put("state", state == null ? "QUEUED" : state);
        values.put("effect_key", effectKey);
        values.put("resource_key", resourceKey == null ? "device" : resourceKey);
        values.put("expires_at", expiresAt);
        values.put("attempts", 0);
        values.put("updated_at", System.currentTimeMillis());
        return getWritableDatabase().insertWithOnConflict(
                "jobs", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    public synchronized JobRecord nextQueued(long nowMs) {
        Cursor cursor = getReadableDatabase().query(
                "jobs", null,
                "state=? AND (expires_at=0 OR expires_at>?)",
                new String[]{"QUEUED", Long.toString(nowMs)},
                null, null, "updated_at ASC", "1");
        try {
            return cursor.moveToFirst() ? read(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    public synchronized List<JobRecord> queuedJobs() {
        List<JobRecord> records = new ArrayList<>();
        Cursor cursor = getReadableDatabase().query("jobs", null, "state='QUEUED'",
                null, null, null, "updated_at ASC");
        try {
            while (cursor.moveToNext()) records.add(read(cursor));
        } finally {
            cursor.close();
        }
        return records;
    }

    public synchronized String stateOf(String jobId) {
        Cursor cursor = getReadableDatabase().query("jobs", new String[]{"state"},
                "job_id=?", new String[]{jobId}, null, null, null, "1");
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    public synchronized boolean claim(String jobId) {
        ContentValues values = new ContentValues();
        values.put("state", "CLAIMED");
        values.put("attempts", 1);
        values.put("updated_at", System.currentTimeMillis());
        return getWritableDatabase().update("jobs", values,
                "job_id=? AND state='QUEUED'", new String[]{jobId}) == 1;
    }

    public synchronized void markState(String jobId, String state) {
        ContentValues values = new ContentValues();
        values.put("state", state);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("jobs", values, "job_id=?",
                new String[]{jobId});
    }

    public synchronized void markResult(String jobId, String state, String result,
                                         String error) {
        ContentValues values = new ContentValues();
        values.put("state", state);
        values.put("result_json", result);
        values.put("last_error", error);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("jobs", values, "job_id=?",
                new String[]{jobId});
    }

    public synchronized void recoverNonTerminal() {
        ContentValues values = new ContentValues();
        values.put("state", "QUEUED");
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("jobs", values,
                "state IN ('CLAIMED','RUNNING','VERIFYING')", null);
    }

    public synchronized int pendingCount() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM jobs WHERE state IN " +
                        "('QUEUED','CLAIMED','RUNNING','VERIFYING')", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    private static JobRecord read(Cursor c) {
        return new JobRecord(
                c.getString(c.getColumnIndexOrThrow("job_id")),
                c.getString(c.getColumnIndexOrThrow("mission_id")),
                c.getString(c.getColumnIndexOrThrow("envelope_json")),
                c.getString(c.getColumnIndexOrThrow("state")),
                c.getString(c.getColumnIndexOrThrow("effect_key")),
                c.getString(c.getColumnIndexOrThrow("resource_key")),
                c.getLong(c.getColumnIndexOrThrow("expires_at")),
                c.getInt(c.getColumnIndexOrThrow("attempts")));
    }

    public static final class JobRecord {
        public final String jobId;
        public final String missionId;
        public final String envelopeJson;
        public final String state;
        public final String effectKey;
        public final String resourceKey;
        public final long expiresAt;
        public final int attempts;

        JobRecord(String jobId, String missionId, String envelopeJson, String state,
                  String effectKey, String resourceKey, long expiresAt, int attempts) {
            this.jobId = jobId;
            this.missionId = missionId;
            this.envelopeJson = envelopeJson;
            this.state = state;
            this.effectKey = effectKey;
            this.resourceKey = resourceKey;
            this.expiresAt = expiresAt;
            this.attempts = attempts;
        }
    }
}
