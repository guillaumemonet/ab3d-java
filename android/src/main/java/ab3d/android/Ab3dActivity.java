package ab3d.android;

import ab3d.Ab3dGame;
import ab3d.data.Disks;
import ab3d.data.GameData;
import android.view.KeyEvent;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.display.android.GameActivity;
import fr.eloane.kit.display.android.PadInput;

import java.util.List;

/**
 * Alien Breed 3D on Android, in the kit's game screen (picture, renderings, touch pad, gamepads);
 * the two disks were found before by the kit's launcher.
 */
public final class Ab3dActivity extends GameActivity<Boolean> {

    @Override
    protected boolean ready(DiskSet disks) {
        return disks.disk("disk1").isPresent() && disks.disk("disk2").isPresent();
    }

    @Override
    protected Boolean prepare(DiskSet disks, Progress progress) throws Exception {
        // the menu's GRAPHICS choice is kept in the app's own folder
        System.setProperty("ab3d.home", getFilesDir().getAbsolutePath());
        GameData.use(Disks.mount(disks));
        return Boolean.TRUE;
    }

    @Override
    protected Game game(Boolean prepared) {
        Ab3dGame game = new Ab3dGame(null, new TrackOut());
        game.init();
        return game;
    }

    @Override
    protected Geometry geometry() {
        return Ab3dGame.GEOMETRY;
    }

    /** Fire, open (doors, lifts, switches), next gun and run; pause and leave the level at the top. */
    @Override
    protected List<TouchKey> touchKeys() {
        return List.of(
                TouchKey.action(Button.FIRE, "FIRE"),
                TouchKey.action(Button.FIRE2, "OPEN"),
                TouchKey.action(Button.X, "GUN"),
                TouchKey.action(Button.Y, "RUN"),
                TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT),
                TouchKey.top(Button.SELECT, "MENU", TouchKey.Place.TOP_LEFT));
    }

    /** A keyboard on the phone: the arrows and Ctrl come from the kit, the rest is added here. */
    @Override
    protected void bindKeys(PadInput input) {
        input.bind(KeyEvent.KEYCODE_SPACE, Button.FIRE2)
                .bind(KeyEvent.KEYCODE_ENTER, Button.FIRE)
                .bind(KeyEvent.KEYCODE_SHIFT_RIGHT, Button.Y)
                .bind(KeyEvent.KEYCODE_PERIOD, Button.L)
                .bind(KeyEvent.KEYCODE_SLASH, Button.R)
                .bind(KeyEvent.KEYCODE_TAB, Button.X)
                .bind(KeyEvent.KEYCODE_P, Button.START)
                .bind(KeyEvent.KEYCODE_ESCAPE, Button.SELECT);
    }
}
