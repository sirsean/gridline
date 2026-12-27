package dev.gridline.shared;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One process-wide, coalescing writer. No storage work runs on the UI thread. */
final class PopularityStore {
    private static PopularityStore instance;

    static synchronized PopularityStore get(Context context) {
        if (instance == null)
            instance = new PopularityStore(context.getApplicationContext().getFilesDir());
        return instance;
    }

    private final AtomicFile file;
    private final AtomicFile legacyFile;
    private final Object fileLock = new Object();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private PopularitySession.State latest, pending;
    private boolean scheduled;

    private PopularityStore(File directory) {
        file = new AtomicFile(new File(directory, "popularity-v" + OpenHistory.VERSION + ".bin"));
        legacyFile =
                OpenHistory.VERSION == 1
                        ? null
                        : new AtomicFile(new File(directory, "popularity-v1.bin"));
    }

    private DataInputStream openHistory() throws IOException {
        try {
            return new DataInputStream(new BufferedInputStream(file.openRead()));
        } catch (FileNotFoundException missingCurrentHistory) {
            if (legacyFile == null) throw missingCurrentHistory;
            return new DataInputStream(new BufferedInputStream(legacyFile.openRead()));
        }
    }

    PopularitySession.State load() {
        synchronized (this) {
            if (latest != null) return latest;
        }
        PopularitySession.State state;
        synchronized (fileLock) {
            try (DataInputStream in = openHistory()) {
                state = PopularitySession.State.read(in);
            } catch (FileNotFoundException e) {
                state = PopularitySession.State.empty();
            } catch (IOException e) {
                Log.w("SirseanHome", "Could not read local open counts", e);
                state = PopularitySession.State.empty();
            }
        }
        synchronized (this) {
            if (latest == null) latest = state;
            return latest;
        }
    }

    synchronized void save(PopularitySession.State state) {
        latest = state;
        pending = state;
        if (!scheduled) {
            scheduled = true;
            writer.execute(this::drain);
        }
    }

    private void drain() {
        while (true) {
            PopularitySession.State state;
            synchronized (this) {
                state = pending;
                pending = null;
                if (state == null) {
                    scheduled = false;
                    return;
                }
            }
            synchronized (fileLock) {
                FileOutputStream stream = null;
                try {
                    stream = file.startWrite();
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
                    state.write(out);
                    out.flush();
                    file.finishWrite(stream);
                } catch (IOException e) {
                    if (stream != null) file.failWrite(stream);
                    Log.w("SirseanHome", "Could not save local open counts", e);
                }
            }
        }
    }
}
