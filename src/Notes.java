package dev.anurag.tuck;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.util.*;
import java.util.concurrent.*;

final class Notes extends SQLiteOpenHelper {
    static final ExecutorService disk = Executors.newSingleThreadExecutor();
    static final ExecutorService network = Executors.newSingleThreadExecutor();
    static final String LOCAL="On device", DRAFT="Draft", QUEUED="Queued", SENDING="Sending", SENT="Sent",
        CHECK="Check Notion", AUTH="Check connection", FAILED="Rejected";
    interface AccountHost {
        void account(android.app.Activity activity);
        String notebook();
    }
    private static Notes instance;
    private final String notebook;
    final Vault vault;
    private final Context context;

    static synchronized Notes get(Context context) {
        Context app = context.getApplicationContext();
        String book = app instanceof AccountHost host ? host.notebook() : "";
        if (instance == null || !instance.notebook.equals(book)) instance = new Notes(app, book);
        return instance;
    }

    private Notes(Context context, String book) {
        super(context, book + "notes.db", null, 5);
        notebook = book;
        this.context = context;
        vault = new Vault(context,book);
        setWriteAheadLoggingEnabled(true);
    }

    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes(id TEXT PRIMARY KEY,title TEXT,body TEXT,state TEXT,page TEXT,updated INTEGER)");
        onUpgrade(db,1,5);
    }

    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            add(db,"marks TEXT NOT NULL DEFAULT ''","created INTEGER NOT NULL DEFAULT 0","pinned INTEGER NOT NULL DEFAULT 0",
                "deleted INTEGER NOT NULL DEFAULT 0","remote TEXT NOT NULL DEFAULT ''","rev INTEGER NOT NULL DEFAULT 0",
                "sent INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE notes SET created=updated");
        }
        if (oldVersion < 3) {
            add(db,"base TEXT NOT NULL DEFAULT ''","seen TEXT NOT NULL DEFAULT ''","checked INTEGER NOT NULL DEFAULT 0",
                "split INTEGER NOT NULL DEFAULT 0","partial INTEGER NOT NULL DEFAULT 0","mine INTEGER NOT NULL DEFAULT 0",
                "gone INTEGER NOT NULL DEFAULT 0","twin INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE notes SET remote=replace(remote,'-',''), gone=CASE WHEN deleted>0 THEN 2 ELSE 0 END");
            db.execSQL("CREATE TABLE tombs(remote TEXT PRIMARY KEY, gone INTEGER)");
        }
        // Version 3 stored every smaller heading as the second size, so pages with one are read again.
        if (oldVersion < 4) db.execSQL("UPDATE notes SET seen='' WHERE seen<>'missing' AND marks LIKE '%," + Doc.HEAD2 + ",0,0]%'");
        // The column mine is no longer used. The trail says more.
        if (oldVersion < 5 && newVersion > 4) {
            add(db,"trail TEXT NOT NULL DEFAULT ''");
            db.execSQL("UPDATE notes SET trail='" + Sync.LEGACY + "' WHERE mine=1");
        }
    }

    private static void add(SQLiteDatabase db,String... columns) {
        for (String column : columns) db.execSQL("ALTER TABLE notes ADD COLUMN " + column);
    }

    public void onOpen(SQLiteDatabase db) {
        db.execSQL("UPDATE notes SET state=CASE WHEN remote<>'' THEN ? ELSE ? END WHERE state=?",
            new Object[]{QUEUED,CHECK,SENDING});
    }

    static final class Note {
        final String id,title,body,state,page,marks,remote,base,seen,trail;
        final long updated,created,deleted,rev,sent,checked;
        final boolean pinned,split,partial,twin;
        final int gone;
        Note(Cursor c) {
            id=c.getString(0); title=c.getString(1); body=c.getString(2);
            state=c.getString(3); page=c.getString(4); updated=c.getLong(5);
            marks=c.getString(6); created=c.getLong(7); pinned=c.getInt(8)!=0; deleted=c.getLong(9);
            remote=c.getString(10); rev=c.getLong(11); sent=c.getLong(12);
            base=c.getString(13); seen=c.getString(14); checked=c.getLong(15); split=c.getInt(16)!=0;
            partial=c.getInt(17)!=0; gone=c.getInt(19); twin=c.getInt(20)!=0; trail=c.getString(21);
        }
        Doc doc() { return Doc.from(body,marks); }
        boolean stale() { return SENT.equals(state) && rev!=sent; }
    }

    private List<Note> query(String sql,String... args) {
        List<Note> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql,args)) {
            while (c.moveToNext()) list.add(new Note(c));
        }
        return list;
    }

    private static Note only(List<Note> list) { return list.isEmpty() ? null : list.get(0); }

    Note first(String state) {
        return only(query("SELECT * FROM notes WHERE state=? AND deleted=0 ORDER BY updated LIMIT 1",state));
    }

    Note get(String id) { return only(query("SELECT * FROM notes WHERE id=?",id)); }

    List<Note> list(String search,boolean trash,boolean byEdit) {
        String like = "%" + search.replace("\\","\\\\").replace("%","\\%").replace("_","\\_") + "%";
        return query("SELECT * FROM notes WHERE state<>? AND deleted" + (trash ? ">" : "=") + "0 AND body LIKE ? ESCAPE '\\' ORDER BY "
            + (trash ? "deleted" : "pinned DESC," + (byEdit ? "updated" : "created")) + " DESC",DRAFT,like);
    }

    void save(String id,String title,String body,String marks) {
        SQLiteDatabase db = getWritableDatabase();
        if (title.isEmpty() && body.isEmpty() && marks.isEmpty()) {
            db.delete("notes","id=? AND state=?",new String[]{id,DRAFT});
            return;
        }
        long now = System.currentTimeMillis();
        db.execSQL("INSERT INTO notes(id,title,body,state,page,updated,marks,created,rev) VALUES(?,?,?,?,'',?,?,?,1) " +
            "ON CONFLICT(id) DO UPDATE SET title=excluded.title, body=excluded.body, marks=excluded.marks, " +
            "updated=excluded.updated, rev=rev+1 WHERE state=?",
            new Object[]{id,title,body,DRAFT,now,marks,now,DRAFT});
    }

    void edit(String id,String title,String body,String marks) {
        getWritableDatabase().execSQL("UPDATE notes SET title=?,body=?,marks=?,updated=?,rev=rev+1,twin=0 " +
            "WHERE id=? AND state<>? AND partial=0 AND (body<>? OR marks<>?)",
            new Object[]{title,body,marks,System.currentTimeMillis(),id,DRAFT,body,marks});
    }

    Note fork(Note n,String title,String body,String marks) {
        String id = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        run("INSERT INTO notes(id,title,body,state,page,updated,marks,created,rev,twin) VALUES(?,?,?,?,'',?,?,?,1,1)",
            id,title,body,LOCAL,now,marks,n.created);
        return get(id);
    }

    boolean transition(String id,String from,String to,String page) {
        ContentValues values = new ContentValues();
        values.put("state",to);
        if (page != null) values.put("page",page);
        return getWritableDatabase().update("notes",values,"id=? AND state=?",new String[]{id,from}) == 1;
    }

    boolean tuck(String id,String page) {
        ContentValues values = new ContentValues();
        values.put("state",page.isEmpty() ? LOCAL : QUEUED);
        values.put("page",page);
        values.put("created",System.currentTimeMillis());
        return getWritableDatabase().update("notes",values,"id=? AND state=?",new String[]{id,DRAFT}) == 1;
    }

    /** Asks for delivery. fresh makes a new Notion page instead of updating the known one. */
    boolean queue(String id,String page,boolean fresh) {
        // A refused edit counts as sent so that it is not retried by itself. Asked for again, it is unsent.
        run("UPDATE notes SET sent=0 WHERE id=? AND state=?",id,FAILED);
        ContentValues values = new ContentValues();
        values.put("state",QUEUED);
        values.put("page",page);
        if (fresh) for (String clear : new String[]{"remote","base","seen","trail"}) values.put(clear,"");
        if (fresh) for (String clear : new String[]{"split","partial"}) values.put(clear,0);
        return getWritableDatabase().update("notes",values,"id=? AND deleted=0 AND state NOT IN (?,?)",
            new String[]{id,DRAFT,SENDING}) == 1;
    }

    /**
     * Queues everything Notion does not have yet: notes never sent and notes changed since. retry adds the ones
     * Notion refused. Returns whether anything is waiting.
     */
    boolean queueAll(boolean retry) {
        String page = vault.page();
        if (!page.isEmpty()) {
            SQLiteDatabase db = getWritableDatabase();
            db.execSQL("UPDATE notes SET state=? WHERE deleted=0 AND rev<>sent AND ((state=? AND remote<>'') OR state=?)",
                new Object[]{QUEUED,SENT,FAILED});
            db.execSQL("UPDATE notes SET state=?,page=? WHERE deleted=0 AND (state=? OR (? AND state=?))",
                new Object[]{QUEUED,page,LOCAL,retry ? 1 : 0,AUTH});
        }
        return next() != null || !page.isEmpty() && (!toBin().isEmpty() || !toBury().isEmpty());
    }

    private void each(Collection<String> ids,String sql,Object... args) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String id : ids) {
                Object[] all = Arrays.copyOf(args,args.length+1);
                all[args.length] = id;
                db.execSQL(sql + " WHERE id=?",all);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    void pin(Collection<String> ids,boolean on) { each(ids,"UPDATE notes SET pinned=?",on ? 1 : 0); }

    void trash(Collection<String> ids,boolean on) {
        each(ids,"UPDATE notes SET deleted=?,state=CASE WHEN state='" + DRAFT + "' THEN '" + LOCAL + "' ELSE state END,gone=CASE WHEN gone=2 THEN 0 ELSE gone END",
            on ? System.currentTimeMillis() : 0);
    }

    void erase(Collection<String> ids) {
        for (String id : ids) {
            Note n = get(id);
            if (n != null && !n.remote.isEmpty()) bury(n.remote,n.gone > 0);
        }
        each(ids,"DELETE FROM notes");
    }

    void purge() {
        List<String> ids = new ArrayList<>();
        for (Note n : query("SELECT * FROM notes WHERE deleted>0 AND CAST(deleted AS INTEGER)<" + (System.currentTimeMillis() - 30L*24*3600*1000)))
            ids.add(n.id);
        erase(ids);
    }

    void duplicate(String id) {
        getWritableDatabase().execSQL("INSERT INTO notes(id,title,body,state,page,updated,marks,created,rev) " +
            "SELECT ?,title,body,?,'',?,marks,?,1 FROM notes WHERE id=?",
            new Object[]{UUID.randomUUID().toString(),LOCAL,System.currentTimeMillis(),System.currentTimeMillis(),id});
    }

    synchronized void configure(String page,String token) throws Exception {
        if (page.isEmpty()) vault.clear();
        else vault.save(page,token);
    }

    // Sync state. held is the note open on screen, which sync leaves alone until it is closed.

    private String held;
    volatile Runnable changed;

    synchronized void hold(String id) { held = id; }

    synchronized boolean held(String id) { return id.equals(held); }

    synchronized Note next() {
        return only(query("SELECT * FROM notes WHERE state=? AND deleted=0 AND id<>? ORDER BY updated LIMIT 1",
            QUEUED,held == null ? "" : held));
    }

    Note at(String remote) { return only(query("SELECT * FROM notes WHERE remote=?",remote)); }

    List<Note> linked() { return query("SELECT * FROM notes WHERE remote<>'' AND deleted=0"); }

    List<Note> toBin() { return query("SELECT * FROM notes WHERE remote<>'' AND ((deleted>0 AND gone=0) OR (deleted=0 AND gone=1))"); }

    private void run(String sql,Object... args) { getWritableDatabase().execSQL(sql,args); }

    void link(String id,String remote,String trail) { run("UPDATE notes SET remote=?,trail=? WHERE id=?",remote,trail,id); }

    void trail(String id,String trail) { run("UPDATE notes SET trail=? WHERE id=?",trail,id); }

    void gone(String id,int value) { run("UPDATE notes SET gone=? WHERE id=?",value,id); }

    void checked(String id,String edited) {
        run("UPDATE notes SET seen=?,checked=? WHERE id=?",edited,System.currentTimeMillis(),id);
    }

    /** The page no longer exists for this note, so the note is sent again as a new one. */
    void unlink(String id) {
        run("UPDATE notes SET remote='',base='',seen='',trail='',gone=0,split=0,partial=0,state=? WHERE id=?",QUEUED,id);
    }

    void met(String id) { run("UPDATE notes SET twin=0 WHERE id=?",id); }

    void binned(String id) { run("UPDATE notes SET deleted=?,gone=1 WHERE id=?",System.currentTimeMillis(),id); }

    void revive(String id) { run("UPDATE notes SET deleted=0,gone=0 WHERE id=?",id); }

    void failed(Note n,String state) {
        run("UPDATE notes SET state=?,checked=?,sent=CASE WHEN ? THEN ? ELSE sent END WHERE id=? AND state=?",
            state,System.currentTimeMillis(),FAILED.equals(state) ? 1 : 0,n.rev,n.id,SENDING);
    }

    /** Both sides hold n as it was read. r is null when the page could not be read back. */
    void agree(Note n,Sync.Remote r) {
        run("UPDATE notes SET state=?,sent=?,base=?,seen=?,checked=?,split=?,trail='' WHERE id=?",SENT,n.rev,
            r == null ? "" : r.hash,r == null ? "" : r.edited,System.currentTimeMillis(),
            r == null ? (n.split ? 1 : 0) : r.split ? 1 : 0,n.id);
    }

    /** Gives a note its real heading sizes. This is not an edit, so there is nothing to send. */
    synchronized boolean lift(Note n,Doc doc,String base) {
        Note now = get(n.id);
        if (now == null || now.rev != n.rev || held(n.id)) return false;
        run("UPDATE notes SET marks=?,base=? WHERE id=?",doc.marks(),base,n.id);
        return true;
    }

    /** Replaces the note with the page. copy first keeps the phone's version as a separate note. */
    synchronized void take(Note n,Sync.Remote r,boolean copy) {
        Note now = get(n.id);
        if (now == null || now.rev != n.rev || held(n.id)) {
            transition(n.id,SENDING,QUEUED,null);
            return;
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (copy) run("INSERT INTO notes(id,title,body,state,page,updated,marks,created,rev,twin) " +
                "SELECT ?,title,body,?,'',updated,marks,created,1,1 FROM notes WHERE id=?",UUID.randomUUID().toString(),LOCAL,n.id);
            Doc doc = r.doc;
            boolean split = r.split, renamed = false;
            String old = n.title.trim();
            if (split && !copy && !n.split && !r.partial && !old.isEmpty() && r.body.body().trim().split("\n",2)[0].trim().equals(old)) {
                doc = r.body.copy();
                int at = doc.text.indexOf(old);
                doc.splice(at,doc.lineEnd(at)-at,new Doc(r.title));
                split = false;
                renamed = true;
            }
            long rev = n.rev + 1;
            run("UPDATE notes SET title=?,body=?,marks=?,updated=?,rev=?,sent=?,state=?,base=?,seen=?,checked=?,split=?,partial=?,trail='',twin=0 WHERE id=?",
                Doc.title(doc.body()),doc.body(),doc.marks(),Sync.time(r.edited),rev,renamed ? n.rev : rev,renamed ? QUEUED : SENT,
                r.hash,r.edited,System.currentTimeMillis(),split ? 1 : 0,r.partial ? 1 : 0,n.id);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    /** A page Tuck has no link to: either a note whose delivery was never confirmed, or a new page made in Notion. */
    void adopt(Sync.Remote r) throws org.json.JSONException {
        String body = r.doc.body();
        for (Note n : query("SELECT * FROM notes WHERE remote='' AND deleted=0 AND state IN (?,?) AND body=?",CHECK,SENT,body)) {
            if (r.partial || r.split || !Sync.sends(n,r)) continue;
            if (held(n.id)) return;
            run("UPDATE notes SET remote=? WHERE id=?",r.id,n.id);
            agree(n,r);
            return;
        }
        run("INSERT INTO notes(id,title,body,state,page,updated,marks,created,rev,sent,remote,base,seen,checked,split,partial) " +
            "VALUES(?,?,?,?,?,?,?,?,1,1,?,?,?,?,?,?)",UUID.randomUUID().toString(),Doc.title(body),body,SENT,vault.page(),
            Sync.time(r.edited),r.doc.marks(),r.created,r.id,r.hash,r.edited,System.currentTimeMillis(),r.split ? 1 : 0,r.partial ? 1 : 0);
    }

    /** After a full look at Notion, a note that might have arrived but did not is safe to send again. */
    void recheck() {
        run("UPDATE notes SET state=? WHERE state=? AND remote='' AND checked<?",QUEUED,CHECK,System.currentTimeMillis()-60_000);
    }

    private Set<String> tombs(String where) {
        Set<String> set = new HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT remote FROM tombs" + where,null)) {
            while (c.moveToNext()) set.add(c.getString(0));
        }
        return set;
    }

    Set<String> buried() { return tombs(""); }

    Set<String> toBury() { return tombs(" WHERE gone=0"); }

    void bury(String remote,boolean gone) { run("INSERT OR REPLACE INTO tombs VALUES(?,?)",remote,gone ? 1 : 0); }

    private SharedPreferences prefs() { return context.getSharedPreferences(notebook+"sync",Context.MODE_PRIVATE); }

    void trouble(String text) { prefs().edit().putString("trouble",text).apply(); }

    String trouble() { return vault.page().isEmpty() ? "" : prefs().getString("trouble",""); }

    void stamp() { prefs().edit().putLong("last",System.currentTimeMillis()).apply(); }

    long last() { return prefs().getLong("last",0); }
}
