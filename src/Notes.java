package dev.anurag.tuck;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;

final class Notes extends SQLiteOpenHelper {
    static final ExecutorService disk = Executors.newSingleThreadExecutor();
    static final ExecutorService network = Executors.newSingleThreadExecutor();
    static final String LOCAL="On device", DRAFT="Draft", QUEUED="Queued", SENDING="Sending", SENT="Sent",
        CHECK="Check Notion", AUTH="Check connection", FAILED="Rejected";
    private static Notes instance;
    final Vault vault;

    static synchronized Notes get(Context context) {
        if (instance == null) instance = new Notes(context.getApplicationContext());
        return instance;
    }

    private Notes(Context context) {
        super(context, "notes.db", null, 1);
        vault = new Vault(context);
        setWriteAheadLoggingEnabled(true);
    }

    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes(id TEXT PRIMARY KEY,title TEXT,body TEXT,state TEXT,page TEXT,updated INTEGER)");
    }

    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException();
    }

    public void onOpen(SQLiteDatabase db) {
        db.execSQL("UPDATE notes SET state=? WHERE state=?", new Object[]{CHECK,SENDING});
    }

    static final class Note {
        final String id,title,body,state,page;
        final long updated;
        Note(Cursor c) {
            id=c.getString(0); title=c.getString(1); body=c.getString(2);
            state=c.getString(3); page=c.getString(4); updated=c.getLong(5);
        }
    }

    Note first(String state) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM notes WHERE state=? ORDER BY updated LIMIT 1",new String[]{state})) {
            return c.moveToFirst() ? new Note(c) : null;
        }
    }

    static long start(LocalDate day) {
        return day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    int todayCount() {
        LocalDate today=LocalDate.now();
        return (int)DatabaseUtils.longForQuery(getReadableDatabase(),
            "SELECT count(*) FROM notes WHERE state<>? AND updated>=? AND updated<?",
            new String[]{DRAFT,""+start(today),""+start(today.plusDays(1))});
    }

    List<Note> history(LocalDate day) {
        List<Note> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM notes WHERE state<>? AND updated>=? AND updated<? ORDER BY updated",
                new String[]{DRAFT,""+start(day),""+start(day.plusDays(1))})) {
            while (c.moveToNext()) list.add(new Note(c));
        }
        return list;
    }

    void save(String id,String title,String body) {
        SQLiteDatabase db = getWritableDatabase();
        if (title.isEmpty() && body.isEmpty()) {
            db.delete("notes","id=? AND state=?",new String[]{id,DRAFT});
            return;
        }
        db.execSQL("INSERT INTO notes VALUES(?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET " +
            "title=excluded.title, body=excluded.body, updated=excluded.updated WHERE state=?",
            new Object[]{id,title,body,DRAFT,"",System.currentTimeMillis(),DRAFT});
    }

    boolean transition(String id,String from,String to,String page) {
        ContentValues values = new ContentValues();
        values.put("state",to);
        if (page != null) values.put("page",page);
        return getWritableDatabase().update("notes",values,"id=? AND state=?",new String[]{id,from}) == 1;
    }

    synchronized void configure(String page,String token) throws Exception {
        if (page.isEmpty()) vault.clear();
        else vault.save(page,token);
    }

    boolean sendOne(Notion.Transport transport) {
        Note note;
        String token;
        synchronized (this) {
            note = first(QUEUED);
            if (note == null) return false;
            try {
                if (!note.page.equals(vault.page()) || note.page.isEmpty()) throw new IllegalStateException();
                token = vault.token();
            } catch (Exception ex) {
                transition(note.id,QUEUED,AUTH,null);
                return true;
            }
            if (!transition(note.id,QUEUED,SENDING,null)) return true;
        }
        String result;
        try {
            int code = transport.post(token,Notion.payload(note.page,note.title,note.body));
            if (code >= 200 && code < 300) result = SENT;
            else if (code == 429) result = QUEUED;
            else if (code == 401 || code == 403 || code == 404) result = AUTH;
            else if (code == 400 || code == 413) result = FAILED;
            else result = CHECK;
        } catch (java.net.UnknownHostException | java.net.ConnectException e) {
            result = QUEUED;
        } catch (Exception e) {
            result = CHECK;
        }
        transition(note.id,SENDING,result,null);
        return !result.equals(QUEUED);
    }
}
