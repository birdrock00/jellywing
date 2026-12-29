/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.car.app.OnDoneCallback;
import androidx.car.app.ScreenManager;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.Action;
import androidx.car.app.model.Item;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.OnClickDelegate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.playback.QueueSnapshot;

/**
 * Seam C gate for {@link QueueScreen} and the NowPlaying Up next entry:
 * rows render in snapshot order with only the current row decorated
 * (ic_now_playing + Playing), every row is tappable, an empty snapshot
 * (the no-player live read) shows the queue empty state, and the Up next
 * header action pushes the queue. Harness mirrors {@code TabHostScreenTest}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class QueueScreenTest {

    private TestCarContext carContext;
    private ScreenManager screenManager;

    @Before
    public void setUp() {
        Context target = ApplicationProvider.getApplicationContext();
        carContext = TestCarContext.createCarContext(target);
        screenManager = carContext.getCarService(ScreenManager.class);
        assertNotNull("TestCarContext must provide a ScreenManager car service", screenManager);
    }

    @Test
    public void onGetTemplateWithNoPlayerShowsEmptyQueueState() {
        Template template = new QueueScreen(carContext).onGetTemplate();
        assertTrue("Empty queue must render a MessageTemplate, got "
                + template.getClass().getName(), template instanceof MessageTemplate);
        MessageTemplate empty = (MessageTemplate) template;
        assertEquals(carContext.getString(R.string.jw_queue_empty),
                empty.getMessage().toString());
        assertNotNull("Empty queue state must carry the queue icon", empty.getIcon());
    }

    @Test
    public void buildTemplateRendersSnapshotInOrderWithCurrentRowMarked() {
        ListTemplate template = (ListTemplate) QueueScreen.buildTemplate(
                new QueueSnapshot(Arrays.asList(
                        new QueueSnapshot.Entry("song-0", "Alpha"),
                        new QueueSnapshot.Entry("song-1", "Beta"),
                        new QueueSnapshot.Entry("song-2", "Gamma")), 1, false),
                carContext);
        assertEquals(carContext.getString(R.string.jw_up_next),
                template.getHeader().getTitle().toString());
        List<Item> rows = template.getSingleList().getItems();
        assertEquals(3, rows.size());
        assertEquals("Alpha", ((Row) rows.get(0)).getTitle().toString());
        assertEquals("Beta", ((Row) rows.get(1)).getTitle().toString());
        assertEquals("Gamma", ((Row) rows.get(2)).getTitle().toString());
        // Only the current row is decorated; the others are title-only.
        assertNull("Non-current row must carry no image", ((Row) rows.get(0)).getImage());
        assertNull("Non-current row must carry no text", ((Row) rows.get(0)).getText());
        assertNotNull("Current row must carry the now-playing icon",
                ((Row) rows.get(1)).getImage());
        assertEquals(carContext.getString(R.string.jw_queue_playing),
                ((Row) rows.get(1)).getText().toString());
        assertNull("Non-current row must carry no image", ((Row) rows.get(2)).getImage());
        assertNull("Non-current row must carry no text", ((Row) rows.get(2)).getText());
    }

    @Test
    public void buildTemplateWithNoCurrentIndexMarksNoRowPlaying() {
        ListTemplate template = (ListTemplate) QueueScreen.buildTemplate(
                new QueueSnapshot(Arrays.asList(
                        new QueueSnapshot.Entry("song-0", "Alpha"),
                        new QueueSnapshot.Entry("song-1", "Beta")), -1, false),
                carContext);
        for (Item item : template.getSingleList().getItems()) {
            assertNull("Idle queue must mark no row as playing", ((Row) item).getImage());
            assertNull("Idle queue must mark no row as playing", ((Row) item).getText());
        }
    }

    @Test
    public void buildTemplateEmptySnapshotShowsQueueEmptyState() {
        Template template = QueueScreen.buildTemplate(QueueSnapshot.empty(), carContext);
        assertTrue("Empty snapshot must render a MessageTemplate, got "
                + template.getClass().getName(), template instanceof MessageTemplate);
        assertEquals(carContext.getString(R.string.jw_queue_empty),
                ((MessageTemplate) template).getMessage().toString());
        assertNotNull("Empty queue state must carry the queue icon",
                ((MessageTemplate) template).getIcon());
    }

    @Test
    public void queueRowsAreTappableAndSeekDoesNotCrashWithoutPlayer() {
        ListTemplate template = (ListTemplate) QueueScreen.buildTemplate(
                new QueueSnapshot(Arrays.asList(
                        new QueueSnapshot.Entry("song-0", "Alpha"),
                        new QueueSnapshot.Entry("song-1", "Beta")), 0, false),
                carContext);
        for (Item item : template.getSingleList().getItems()) {
            Row row = (Row) item;
            OnClickDelegate delegate = row.getOnClickDelegate();
            assertNotNull("Every queue row must carry a click delegate", delegate);
            // seekToQueueIndex no-ops with no player; a tap must not crash.
            delegate.sendClick(new OnDoneCallback() {});
        }
    }

    @Test
    public void nowPlayingUpNextActionPushesQueueScreen() {
        Template template = new NowPlayingScreen(carContext).onGetTemplate();
        assertTrue("Now playing must stay a MediaPlaybackTemplate, got "
                + template.getClass().getName(),
                template instanceof MediaPlaybackTemplate);
        MediaPlaybackTemplate playback = (MediaPlaybackTemplate) template;
        assertEquals(carContext.getString(R.string.jw_root_header),
                playback.getHeader().getTitle().toString());
        List<Action> endActions = playback.getHeader().getEndActions();
        assertNotNull("Now playing header must carry end actions", endActions);
        assertEquals(1, endActions.size());
        assertEquals(carContext.getString(R.string.jw_up_next),
                endActions.get(0).getTitle().toString());
        int before = screenManager.getStackSize();
        OnClickDelegate delegate = endActions.get(0).getOnClickDelegate();
        assertNotNull("Up next action must carry a click delegate", delegate);
        delegate.sendClick(new OnDoneCallback() {});
        assertEquals("Up next must push a screen", before + 1, screenManager.getStackSize());
        assertTrue("Up next must push QueueScreen, got "
                + screenManager.getTop().getClass().getName(),
                screenManager.getTop() instanceof QueueScreen);
    }
}
