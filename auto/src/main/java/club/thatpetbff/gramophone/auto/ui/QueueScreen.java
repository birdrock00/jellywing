/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.playback.QueueSnapshot;

/**
 * Up next: the live playback queue as a {@link ListTemplate}, read fresh
 * from {@link JellywingMediaLibraryService#queueSnapshot()} on every
 * {@link #onGetTemplate()} so rows always follow the player's timeline
 * (including shuffle order). The current row is the only decorated one
 * ({@code ic_now_playing} + the Playing text); every row taps to seek to
 * its queue position. An empty/idle queue renders the shared empty state
 * with the queue icon, never a blank frame.
 */
public class QueueScreen extends Screen {

    public QueueScreen(CarContext carContext) {
        super(carContext);
    }

    @Override
    public Template onGetTemplate() {
        return buildTemplate(JellywingMediaLibraryService.queueSnapshot(), getCarContext());
    }

    /**
     * Builds the queue template from a snapshot. Package-visible for
     * {@code QueueScreenTest}: the live snapshot is a static player read
     * that is empty without a player, so tests supply snapshots directly
     * and drive the same row-building path {@link #onGetTemplate()} uses.
     */
    static Template buildTemplate(QueueSnapshot snapshot, CarContext context) {
        if (snapshot == null || snapshot.getEntries().isEmpty()) {
            return StateScreens.empty(
                    ArtLoader.categoryIcon(context, R.drawable.ic_queue),
                    context.getString(R.string.jw_queue_empty));
        }
        List<QueueSnapshot.Entry> entries = snapshot.getEntries();
        ItemList.Builder items = new ItemList.Builder();
        for (int index = 0; index < entries.size(); index++) {
            final int queueIndex = index;
            Row.Builder row = new Row.Builder().setTitle(titleOf(entries.get(index)));
            if (index == snapshot.getCurrentIndex()) {
                row.setImage(ArtLoader.categoryIcon(context, R.drawable.ic_now_playing))
                        .addText(context.getString(R.string.jw_queue_playing));
            }
            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick() {
                    JellywingMediaLibraryService.seekToQueueIndex(queueIndex);
                }
            });
            items.addItem(row.build());
        }
        return new ListTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(context.getString(R.string.jw_up_next))
                        .build())
                .setSingleList(items.build())
                .build();
    }

    /** Snapshot title, falling back to the entry id (never a null title). */
    private static CharSequence titleOf(QueueSnapshot.Entry entry) {
        if (entry.getTitle() != null && entry.getTitle().length() > 0) {
            return entry.getTitle();
        }
        return entry.getId() == null ? "" : entry.getId();
    }
}
