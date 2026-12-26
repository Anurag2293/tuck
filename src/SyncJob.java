package dev.anurag.tuck;

import android.app.job.*;
import android.content.*;

public final class SyncJob extends JobService {
    private static final int ID = 1;
    private volatile JobParameters active;

    static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(ID) != null) return;
        JobInfo job = new JobInfo.Builder(ID,new ComponentName(context,SyncJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setBackoffCriteria(60000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) throw new IllegalStateException();
    }

    public boolean onStartJob(JobParameters params) {
        active = params;
        Notes notes = Notes.get(this);
        Notes.network.execute(() -> {
            boolean retry = true;
            try {
                while (active == params && notes.first(Notes.QUEUED) != null) {
                    if (!notes.sendOne(Notion::post)) break;
                    Thread.sleep(400);
                }
                retry = notes.first(Notes.QUEUED) != null;
            } catch (Exception ignored) {}
            if (active == params) {
                jobFinished(params,retry);
                if (!retry) Notes.disk.execute(() -> {
                    if (notes.first(Notes.QUEUED) != null) schedule(this);
                });
            }
        });
        return true;
    }

    public boolean onStopJob(JobParameters params) {
        if (active == params) active = null;
        return true;
    }
}
