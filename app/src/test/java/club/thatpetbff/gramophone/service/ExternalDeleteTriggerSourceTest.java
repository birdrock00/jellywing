package club.thatpetbff.gramophone.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Source-contract tests for the external delete command (same precedent as
 * {@code FavoriteExternalTriggerSourceTest}).
 *
 * <p>Favorite and delete are not the same kind of command. Losing a favorite is annoying and
 * recoverable; this one removes the file from the server for every client, and it reaches the
 * app from a broadcast, with no screen, no dialog and no chance for the user to back out. So
 * the narrowness of its reach - the playing item, only that item, always recorded first - is
 * worth pinning down here rather than trusting to the reader of a 3 000-line service.
 */
public class ExternalDeleteTriggerSourceTest {

    private static final String SERVICE =
            "src/main/java/club/thatpetbff/gramophone/service/MusicService.java";
    private static final String RECEIVER =
            "src/main/java/club/thatpetbff/gramophone/service/receivers/ExternalControlReceiver.java";
    private static final String DELETE_UTIL =
            "src/main/java/club/thatpetbff/gramophone/util/LibraryDeleteUtil.java";
    private static final String DIALOG =
            "src/main/java/club/thatpetbff/gramophone/dialogs/DeleteFromLibraryDialog.java";
    private static final String MANIFEST = "src/main/AndroidManifest.xml";

    /** It may delete the song that is playing and nothing else, ever. */
    @Test
    public void testItCanOnlyDeleteThePlayingItem() throws Exception {

        String block = caseBlock(read(SERVICE), "ACTION_DELETE_LIBRARY");

        assertTrue("must resolve the id from the queue, not from the caller; block: " + block,
                block.contains("queueManager.getCurrentSong()"));
        assertTrue("must delete exactly that id; block: " + block,
                block.contains("deleteFromLibrary(this, current.id)"));
        assertFalse("must not read an id out of the incoming Intent - a broadcast that names "
                + "an arbitrary item id is a remote file delete; block: " + block,
                block.contains("getExtra") || block.contains("getStringExtra"));
    }

    /** Silence, not a crash or a toast, when nothing is playing. */
    @Test
    public void testNothingPlayingJustStops() throws Exception {

        String block = caseBlock(read(SERVICE), "ACTION_DELETE_LIBRARY");

        assertTrue("must bail out when there is no current song; block: " + block,
                block.contains("current == null || TextUtils.isEmpty(current.id)"));
        int guard = block.indexOf("nothing is playing");
        assertTrue("and must say so under the delete tag, not the favorite one; block: " + block,
                block.indexOf("LibraryDeleteUtil.TAG") < guard);
    }

    /** Irreversible action: the log has to name what was removed before it is removed. */
    @Test
    public void testItRecordsTheItemBeforeRemovingIt() throws Exception {

        String block = caseBlock(read(SERVICE), "ACTION_DELETE_LIBRARY");

        int logged = block.indexOf("external delete request for");
        int deleted = block.indexOf("deleteFromLibrary");
        assertTrue("must log the request; block: " + block, logged >= 0);
        assertTrue("the log line must come first, since after the delete the item may be "
                + "unanswerable; block: " + block, logged < deleted);
        assertTrue("the log must name the item, not just its id; block: " + block,
                block.contains("current.title"));
    }

    /** The receiver is the door; a new action nobody let through the door does nothing. */
    @Test
    public void testTheReceiverLetsTheDeleteActionIn() throws Exception {

        String receiver = read(RECEIVER);

        assertTrue("receiver must accept the delete action; body: " + receiver,
                receiver.contains("MusicService.ACTION_DELETE_LIBRARY.equals(action)"));
    }

    /** Declared on the same explicit component, and derived from the package like the rest. */
    @Test
    public void testTheActionIsDeclaredAndNotHardCoded() throws Exception {

        String manifest = read(MANIFEST);
        int receiverAt = manifest.indexOf("ExternalControlReceiver");
        assertTrue("receiver must be declared", receiverAt >= 0);
        String block = manifest.substring(receiverAt, receiverAt + 900);
        assertTrue("the delete action must be registered on it; block: " + block,
                block.contains("${applicationId}.delete.library"));

        String service = read(SERVICE);
        assertTrue("the action must follow the application id, so a debug build cannot be "
                + "driven by a release-build command and vice versa; body: " + service,
                service.contains(
                        "ACTION_DELETE_LIBRARY = PACKAGE_NAME + \".delete.library\""));
    }

    /** The in-app path keeps its confirmation; only the external path gives it up. */
    @Test
    public void testTappingDeleteStillAsksFirst() throws Exception {

        String dialog = read(DIALOG);
        assertTrue("the dialog must still be the one that confirms; body: " + dialog,
                dialog.contains("deleteFromLibrary"));

        String service = read(SERVICE);
        int calls = 0;
        for (int i = service.indexOf("deleteFromLibrary"); i >= 0;
                i = service.indexOf("deleteFromLibrary", i + 1)) {
            calls++;
        }
        assertTrue("the service must add exactly one delete call site, the external one; calls: "
                + calls, calls == 1);

        String util = read(DELETE_UTIL);
        assertTrue("the util itself must still refuse an empty id; body: " + util,
                util.contains("itemId.trim().isEmpty()"));
    }

    /** One switch arm of onStartCommand, from its case label to the next one. */
    private static String caseBlock(String source, String caseName) {

        int start = source.indexOf("case " + caseName + ":");
        assertTrue("missing case " + caseName, start >= 0);
        int next = source.indexOf("\n                    case ", start + caseName.length() + 6);
        int endDefault = source.indexOf("\n                    default:", start);
        if (next < 0) next = endDefault;
        assertTrue("unterminated switch after " + caseName, next > start);
        return source.substring(start, next);
    }

    private static String read(String relativeToAppModule) throws Exception {

        return new String(Files.readAllBytes(
                new File(relativeToAppModule).toPath()), StandardCharsets.UTF_8);
    }
}
