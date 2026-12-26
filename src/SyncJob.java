package dev.anurag.tuck;

import android.app.job.*;
import android.content.*;

/** Runs sync when there is a network: soon after something changes, and every hour to pick up Notion's changes. */
public final class SyncJob extends JobService {
    private static final int SOON = 1, HOURLY = 2;
    private static volatile boolean running, again;
    private volatile boolean stopped;
    static Notion.Transport wire = Notion::call;

    static void schedule(Context context) {
        if (running) { again = true; return; }
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        ComponentName self = new ComponentName(context,SyncJob.class);
        if (scheduler.schedule(new JobInfo.Builder(SOON,self).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setBackoffCriteria(60000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build()) != JobScheduler.RESULT_SUCCESS)
            throw new IllegalStateException();
        if (scheduler.getPendingJob(HOURLY) == null) scheduler.schedule(new JobInfo.Builder(HOURLY,self)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(3600000).build());
    }

    public boolean onStartJob(JobParameters params) {
        stopped = false;
        Notes notes = Notes.get(this);
        Notes.network.execute(() -> {
            running = true;
            boolean done = false;
            try {
                notes.queueAll(false);
                do {
                    again = false;
                    done = new Sync(notes,wire,() -> !stopped).run();
                } while (again && done && !stopped);
            } catch (RuntimeException e) { android.util.Log.e("Tuck","Sync failed",e); }
            running = false;
            Runnable changed = notes.changed;
            if (changed != null) changed.run();
            if (stopped) return;
            jobFinished(params,!done && params.getJobId() == SOON);
            if (again && done) schedule(this);
        });
        return true;
    }

    public boolean onStopJob(JobParameters params) {
        stopped = true;
        return params.getJobId() == SOON;
    }
}
