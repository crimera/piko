package app.morphe.extension.newx.misc;

import android.content.Context;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import app.morphe.extension.crimera.downloader.engine.Reservation;
import app.morphe.extension.crimera.downloader.engine.TransferObserver;
import app.morphe.extension.crimera.downloader.engine.TransferOutcome;
import app.morphe.extension.crimera.downloader.engine.TransferRunner;
import app.morphe.extension.crimera.downloader.model.DownloadRequest;

/** Keeps GIF normalization inside the transfer's completion and cancellation boundary. */
final class NewXDownloadTransfer implements TransferRunner {
    interface Completion {
        void complete(Context context, Reservation reservation) throws IOException;
    }

    interface GifProcessor {
        TransferOutcome process(Reservation reservation, BooleanSupplier cancelled);
    }

    private final TransferRunner transfer;
    private final GifProcessor processor;
    private final Completion completion;
    private final ConcurrentHashMap<Integer, TransferState> states = new ConcurrentHashMap<>();

    NewXDownloadTransfer(TransferRunner transfer, GifProcessor processor, Completion completion) {
        this.transfer = transfer;
        this.processor = processor;
        this.completion = completion;
    }

    @Override
    public TransferOutcome run(Context context, Reservation reservation, DownloadRequest request,
                               int id, TransferObserver observer) {
        TransferState state = states.computeIfAbsent(id, ignored -> new TransferState());
        try {
            TransferOutcome outcome = transfer.run(context, reservation, request, id, observer);
            synchronized (state) {
                state.downloading = false;
            }
            if (state.cancelled) return TransferOutcome.cancelled();
            if (outcome == null || outcome.kind() != TransferOutcome.Kind.SAVED) return outcome;
            if (DownloadRemuxer.isGifMp4(request.url(), reservation.fileName(), reservation.mimeType())) {
                TransferOutcome processed = processor.process(reservation, () -> state.cancelled);
                if (state.cancelled) return TransferOutcome.cancelled();
                if (processed == null || processed.kind() != TransferOutcome.Kind.SAVED) return processed;
                outcome = processed;
            }
            completion.complete(context, reservation);
            return state.cancelled ? TransferOutcome.cancelled() : outcome;
        } finally {
            states.remove(id, state);
        }
    }

    @Override
    public void cancel(int id) {
        if (id <= 0) return;
        TransferState state = states.computeIfAbsent(id, ignored -> new TransferState());
        synchronized (state) {
            state.cancelled = true;
            // HttpTransfer forgets cancellation on return. Do not leave a new HTTP cancel
            // flag behind when cancellation actually belongs to the remux stage.
            if (state.downloading) transfer.cancel(id);
        }
    }

    private static final class TransferState {
        volatile boolean cancelled;
        boolean downloading = true;
    }
}
