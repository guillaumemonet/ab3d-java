package ab3d.engine;

import ab3d.data.GameObject;
import ab3d.data.GunData;
import ab3d.data.Level;
import ab3d.data.Zone;

/**
 * {@code ObjectHandler}, transcribed from source/anims, together with the loop
 * in source/jg.s that decides which objects it bothers with.
 *
 * Two things happen a frame. First jg.s builds a bitmap of the zones the
 * viewer's own zone lists as visible and sets the {@code worry} byte of every
 * object standing in one of them; then {@code ObjectHandler} walks the list,
 * copies each record's zone into {@code GraphicRoom}, and for the objects that
 * are worried about dispatches on byte 16 -- the type. Nothing far away is ever
 * looked at, which is why the game can afford a per-object test this direct.
 *
 * The four pickups are here. The rest of the types are enemies, the barrel,
 * the gas pipe and the shots, and each is its own class; the dispatch below
 * names them in the original's order.
 */
public final class ObjectHandler {

    /** Offset of the {@code worry} byte that jg.s arms and each routine tests. */
    private static final int WORRY = 62;
    /** Offset of {@code ObjInTop}, the byte that says the object is on the upper storey. */
    private static final int OBJ_IN_TOP = 63;
    /** The zone word at twelve, copied word for word into {@code GraphicRoom} at twenty-six. */
    private static final int IN_PLAY_ZONE = 12, GRAPHIC_ROOM = 26;
    /** The type byte and, for a key, the condition bits it grants. */
    private static final int TYPE = 16, GRANTS = 17;

    /** The dispatch values {@code ObjectHandler} branches on. */
    public static final int TYPE_NASTY = 0, TYPE_MEDIKIT = 1, TYPE_GUN = 3,
                            TYPE_KEY = 4, TYPE_AMMO = 9;
    /** {@code HealFactor} and {@code AmmoType} are both declared at offset eighteen: the same word. */
    private static final int EXTRA = 18;
    /** Fifteen by fifteen, written into the size word at fourteen: what a clip draws as, whatever the file says. */
    private static final int CLIP_SIZE = 0x0f0f;
    /**
     * {@code AMGR}, a table of the eight words 3, 4, 5, 0, 29, 0, 0, 28.
     *
     * The box a clip draws as, indexed by the gun it feeds -- the same order as
     * the gun records. Three of the eight are nought because three of the guns
     * have no clip anyone ever placed.
     */
    private static final int[] AMMO_GRAPHIC = {3, 4, 5, 0, 29, 0, 0, 28};
    /** The ceiling {@code PLR1_energy} is compared against, as a signed word. */
    public static final int ENERGY_MAX = 127;
    /** The reach handed to {@code CheckHit} as a hundred times a hundred: squared, so no root is taken. */
    private static final int REACH = 100;
    /** Fifteen by fifteen, written into the size word at fourteen: the sprite size a key always has. */
    private static final int KEY_SIZE = 0x0f0f;

    private final Level lv;
    /** The pickups all make a noise of their own on the way out. */
    public Sound sound = Sound.SILENT;
    /** {@code PLR1_GunData}, which the ammunition and gun pickups write into. */
    public GunData guns;
    /** {@code PLR1_energy}, which the medikits raise. */
    public int energy = ENERGY_MAX;
    /** The enemy routines, and the table of what each kind differs by. */
    public Enemy enemies;
    /** The shots in flight, which are objects of type two. */
    public Bullets bullets;
    /** {@code ItsABarrel}. */
    public Barrel barrel;
    /** {@code ItsAGasPipe}. */
    public GasPipe gasPipe;
    /** {@code ItsARobot}. */
    public Robot robot;
    public ab3d.data.GunData gunData;
    /** {@code TempFrames}, which the enemies move and count timers by. */
    public int frames = 1;
    /** Where the player is, for the enemies that look for them. */
    public int playerY;
    /** {@code PLR1_sinval} and {@code PLR1_cosval}, for the ones that circle. */
    public int sinval, cosval;

    /** Keys taken since the level began, for checking. */
    public int keysTaken;
    /** And the rest, for checking. */
    public int medikitsTaken, gunsTaken, clipsTaken;
    /** Which bits the last pickup granted, for checking. */
    public int lastGrant;

    public ObjectHandler(Level level) {
        this.lv = level;
    }

    /**
     * The jg.s loop: 127 is ORed into the {@code worry} byte of everything in view.
     *
     * The bitmap is a byte per eight zones and the test is a bit test, but a
     * set of zone numbers says the same thing. Note that the byte is only ever
     * set here -- a branch that has finished with an object clears it itself, so
     * one that no-one handles stays armed until it leaves the view.
     */
    public void arm(Zone here) {
        boolean[] awake = new boolean[lv.zones.length];
        for (Zone.GraphEntry e : here.graphics) {
            int z = e.graphNumber();
            if (z >= 0 && z < awake.length) {
                awake[z] = true;                       // the zone's bit set in the bitmap
            }
        }
        for (int i = 0; i < lv.objects.size(); i++) {
            int base = lv.ptrObjects + i * GameObject.SIZE;
            if (lv.data.s16(base) < 0) {
                break;                                 // a negative first word ends the list
            }
            int zone = lv.data.s16(base + IN_PLAY_ZONE);
            if (zone < 0 || zone >= awake.length || !awake[zone]) {
                continue;                              // no zone, or a zone out of view
            }
            lv.data.setU8(base + WORRY, lv.data.u8(base + WORRY) | 127);
        }
    }

    /**
     * {@code Objectloop}: one pass over the object list.
     *
     * @param conditions the current {@code Conditions}
     * @return what it becomes
     */
    public int update(int playerZone, int playerX, int playerZ,
                      boolean playerInTop, int conditions) {
        // The three pools of twenty -- the player's shots, the enemies' shots,
        // and OtherNastyData where the trees sow eyeballs -- are not walked
        // apart. They are records of this same list, straight after the placed
        // objects in every one of the sixteen levels (PoolProbe), so this loop
        // reaches them as the original's does. A shot runs because its spawn
        // sets worry and nothing clears it. Walking the pools a second time, as
        // this port once did, flew every shot at twice its speed.
        for (int i = 0; i < lv.objects.size(); i++) {
            GameObject o = lv.objects.get(i);
            int base = lv.ptrObjects + i * GameObject.SIZE;
            if (lv.data.s16(base) < 0) {
                break;                                 // a negative first word ends the list
            }
            int zone = lv.data.s16(base + IN_PLAY_ZONE);
            lv.data.setS16(base + GRAPHIC_ROOM, zone);  // every object, every frame
            o.zone = zone;
            if (worry(base) == 0) {
                continue;                              // dontworryyourprettyhead
            }
            int type = lv.data.s8(base + TYPE);
            if (type == 2 && bullets != null && gunData != null) {
                bullets.update(base, frames, gunData);   // JUMPBULLET
                continue;
            }
            if (type == Barrel.TYPE && barrel != null) {
                barrel.update(base, new AlienControl.Spot(playerZone, playerInTop,
                        playerX, playerZ, playerY >> 7));       // JUMPBARREL
                continue;
            }
            if (type == GasPipe.TYPE && gasPipe != null) {
                gasPipe.update(base, frames);                   // JUMPGASPIPE
                continue;
            }
            if (type == Robot.TYPE && robot != null) {
                robot.update(base, frames, playerX, playerZ, playerY,
                             playerZone, playerInTop);           // JUMPROBOT
                continue;
            }
            Enemy.Kind kind = Enemy.kindOf(type);
            if (kind != null && enemies != null) {
                enemies.update(kind, base, frames, playerX, playerZ, playerY,
                               playerZone, playerInTop, sinval, cosval);
                continue;
            }
            switch (type) {
                case TYPE_KEY -> conditions = key(o, base, playerZone, playerX,
                        playerZ, playerInTop, conditions);
                case TYPE_MEDIKIT -> medikit(o, base, playerZone, playerX,
                        playerZ, playerInTop);
                case TYPE_GUN -> gun(o, base, playerZone, playerX, playerZ,
                        playerInTop);
                case TYPE_AMMO -> ammo(o, base, playerZone, playerX, playerZ,
                        playerInTop);
                default -> { }
            }
            // Five and eleven are the two players, whose records are in this
            // list but are moved by their own control code. Every other type
            // a level places has its routine above.
        }
        syncDrawnState();
        return conditions;
    }

    /**
     * Copies back what the routines just wrote, for the drawing to read.
     *
     * The original has no such step: every routine writes into the object's own
     * record and {@code ObjDraw} reads that same record, so there is nothing to
     * keep in step. This port keeps a {@link GameObject} beside the record and
     * draws from it, which is faster to walk but has to be told.
     *
     * It runs after the routines rather than before them. Refreshed first, every
     * one of these would be a frame behind -- an alien would draw the pose it
     * held last time, and a body would take an extra frame to reach the floor.
     */
    private void syncDrawnState() {
        for (int i = 0; i < lv.objects.size(); i++) {
            int base = lv.ptrObjects + i * GameObject.SIZE;
            if (lv.data.s16(base) < 0) {
                break;
            }
            GameObject o = lv.objects.get(i);
            o.slot = lv.data.s16(base + Obj.SLOT);
            o.frame = lv.data.s16(base + Obj.FRAME);
            o.height = lv.data.s16(base + Obj.HEIGHT);
            o.brightness = lv.data.s16(base + Obj.BRIGHT);
            o.inUpperStorey = lv.data.u8(base + Obj.IN_TOP) != 0;
            // The pickups set their own size every frame -- fifteen by fifteen
            // for a key or a clip, thirty-one by thirty-one for a barrel and
            // thirty-two by thirty-two while it goes up
            o.spriteWidth = lv.data.u8(base + Obj.SPRITE_SIZE);
            o.spriteHeight = lv.data.u8(base + Obj.SPRITE_SIZE + 1);
            // and the later enemies their size in the world as well -- the worm
            // is ninety by a hundred, the big red thing 254 by 254, and the key
            // it turns into 32 by 32
            o.widthScale = lv.data.u8(base + Obj.SCALE);
            o.heightScale = lv.data.u8(base + Obj.SCALE + 1);
            // GraphicRoom, not the zone it stands in: the two are the same for
            // anything that has not moved, and the routines set this one last
            o.zone = lv.data.s16(base + Obj.GRAPHIC_ROOM);
        }
    }

    private int worry(int base) {
        return lv.data.u8(base + WORRY);
    }

    /**
     * The test the four pickups share: same storey, same zone, within reach.
     *
     * Each of them writes this out again with its own labels, and each does the
     * same four things in the same order -- clear {@code worry}, copy the zone
     * into {@code GraphicRoom}, drop the object to the floor of its own zone,
     * then {@code CheckHit} against a hundred squared. The only real difference
     * is how far above the floor they sit: a key takes the floor as it is, and
     * the others sit thirty-two above it.
     *
     * @param drop what to take off the floor height, which is the one number
     *             that differs between them
     */
    private boolean inReach(int base, int playerZone, int px, int pz,
                            boolean playerInTop, int drop) {
        lv.data.setU8(base + WORRY, 0);                // worry cleared
        lv.data.setS16(base + GRAPHIC_ROOM, lv.data.s16(base + IN_PLAY_ZONE));

        int top = lv.data.u8(base + OBJ_IN_TOP);
        if (((top != 0 ? 1 : 0) ^ (playerInTop ? 1 : 0)) != 0) {
            return false;                              // the storeys differ
        }
        int zone = lv.data.s16(base + IN_PLAY_ZONE);
        if (zone < 0 || zone >= lv.zones.length) {
            return false;
        }
        // the zone's ToZoneFloor long -- or ToUpperFloor when the object is up
        int floor = top != 0 ? lv.zone(zone).upperFloorHeight
                             : lv.zone(zone).floorHeight;
        lv.data.setS16(base + 4, (short) ((floor >> 7) - drop));

        if (zone != playerZone) {
            return false;                              // not the player's zone
        }
        int pt = lv.data.s16(base);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return false;
        }
        long dx = (short) (lv.objectPointX[pt] - px);
        long dz = (short) (lv.objectPointZ[pt] - pz);
        return dx * dx + dz * dz < (long) REACH * REACH;   // strictly less: a hundred is out
    }

    /** Minus one into the zone word at twelve, and the same into {@code GraphicRoom}. */
    private void retire(GameObject o, int base) {
        lv.data.setS16(base + IN_PLAY_ZONE, -1);
        lv.data.setS16(base + GRAPHIC_ROOM, -1);
        o.zone = -1;
    }

    /**
     * {@code ItsAMediKit}.
     *
     * {@code HealFactor} is the word at eighteen, added to the energy and
     * clamped at a hundred and twenty-seven. The routine gives up before
     * anything else when the player is already at full, so a medikit walked over
     * at full health stays where it is.
     */
    private void medikit(GameObject o, int base, int playerZone, int px, int pz,
                         boolean playerInTop) {
        // the floor height is written before anything is tested, so a medikit
        // on a lift rides it whatever the player's health or storey
        lv.data.setU8(base + WORRY, 0);
        int zone = lv.data.s16(base + IN_PLAY_ZONE);
        if (zone >= 0 && zone < lv.zones.length) {
            int floor = lv.data.u8(base + OBJ_IN_TOP) != 0
                    ? lv.zone(zone).upperFloorHeight : lv.zone(zone).floorHeight;
            lv.data.setS16(base + 4, (short) ((floor >> 7) - 32));
        }
        if (energy >= ENERGY_MAX) {
            return;                                    // 127 or more, signed: nothing
        }
        if (!inReach(base, playerZone, px, pz, playerInTop, 32)) {
            return;
        }
        retire(o, base);
        sound.play(Sound.COLLECT, 0, 0, 50, lv.data.u8(base + 1), false);
        energy = Math.min(ENERGY_MAX, energy + lv.data.s16(base + EXTRA));
        medikitsTaken++;
    }

    /**
     * {@code ItsABigGun}.
     *
     * Byte seventeen names the gun, but against {@code PLR1_GunData+32} rather
     * than the table's start -- so the byte is one less than the slot, and a
     * pickup marked nought is the plasma gun. It sets {@code gotgun} and adds
     * that slot's entry of {@code AmmoInGuns}.
     */
    private void gun(GameObject o, int base, int playerZone, int px, int pz,
                     boolean playerInTop) {
        // byte seven, read unsigned, comes off the floor: its own height, not 32
        if (guns == null || !inReach(base, playerZone, px, pz, playerInTop,
                                     lv.data.u8(base + 7))) {
            return;
        }
        int which = lv.data.u8(base + 17);             // byte seventeen, unsigned
        int slot = which + 1;                          // against PLR1_GunData+32
        if (slot < 0 || slot >= GunData.GUNS
                || which >= GunData.AMMO_IN_GUNS.length) {
            return;
        }
        guns.setByte(slot, GunData.GOT_GUN, 0xff);     // every bit of gotgun set
        // AmmoInGuns is indexed with the byte, not the slot
        int add = GunData.AMMO_IN_GUNS[which];
        guns.setWord(slot, GunData.AMMO,
                     (short) (guns.unsigned(slot, GunData.AMMO) + add));
        retire(o, base);
        sound.play(Sound.COLLECT, 0, 0, 50, lv.data.u8(base + 1), false);
        gunsTaken++;
    }

    /**
     * {@code ItsAnAmmoClip}.
     *
     * {@code AmmoType} is the word at eighteen -- the same place a medikit keeps
     * its healing -- and names the gun. What it adds is that gun's own
     * {@code ammoinclip} byte shifted up three, and the check is made before
     * the pickup rather than after: a gun already at eighty clips' worth leaves
     * the box on the floor.
     */
    private void ammo(GameObject o, int base, int playerZone, int px, int pz,
                      boolean playerInTop) {
        if (guns == null) {
            return;
        }
        ammoForPlayer1(o, base, playerZone, px, pz, playerInTop);
        // The same test follows for the second player, played or not: on the ground floor, the
        // clip is then put sixteen above the floor instead of thirty-two -- that is the height it
        // keeps, the second write coming last. A clip already taken has no zone left to stand in.
        int zone = lv.data.s16(base + IN_PLAY_ZONE);
        if (lv.data.u8(base + OBJ_IN_TOP) == 0 && zone >= 0 && zone < lv.zones.length) {
            lv.data.setS16(base + 4, (short) ((lv.zone(zone).floorHeight >> 7) - 16));
        }
    }

    private void ammoForPlayer1(GameObject o, int base, int playerZone, int px, int pz,
                                boolean playerInTop) {
        // The routine opens on its own graphic, before any test: a clip is
        // fifteen by fifteen whatever the level file said, and which box it
        // draws comes from AMGR, indexed by the gun it feeds.
        lv.data.setS16(base + Obj.SPRITE_SIZE, CLIP_SIZE);
        int type = lv.data.s16(base + EXTRA);
        if (type >= 0 && type < AMMO_GRAPHIC.length) {
            lv.data.setS16(base + Obj.FRAME, AMMO_GRAPHIC[type]);
        }
        lv.data.setS16(base + GRAPHIC_ROOM, lv.data.s16(base + IN_PLAY_ZONE));
        lv.data.setU8(base + WORRY, 0);                // worry cleared

        if (!inReach(base, playerZone, px, pz, playerInTop, 32)) {
            return;
        }
        int slot = type;
        if (slot < 0 || slot >= GunData.GUNS) {
            return;
        }
        if (guns.unsigned(slot, GunData.AMMO) >= GunData.AMMO_MAX) {
            return;                                    // eighty times eight or more: kept
        }
        retire(o, base);
        // sample eleven: the ammunition clip has its own noise
        sound.play(Sound.RELOAD, 0, 0, 50, lv.data.u8(base + 1), false);
        int add = guns.byteAt(slot, GunData.CLIP) << 3;
        guns.setWord(slot, GunData.AMMO,
                     (short) (guns.unsigned(slot, GunData.AMMO) + add));
        clipsTaken++;
    }

    /**
     * {@code ItsAKey}.
     *
     * The routine opens with a test on {@code NASTY}: when it is clear the key
     * is removed and grants nothing, because a linked game is handed all its
     * conditions at the start instead. Reading which way that falls takes two
     * files. CONTROLLOOP.s clears the flag just before {@code PLAYTHEGAME} in
     * what is plainly a debugging line -- it sits alone between two banners of
     * asterisks -- but {@code PLAYTHEGAME} itself calls {@code SETPLAYERS}, and
     * that sets every bit of {@code NASTY} on the one-player path and clears it only for
     * the master and slave. The later write wins, so single play always takes
     * the branch below and the flag is not carried here.
     *
     * It then puts the key on the floor of its own zone -- which matters because
     * that floor may be a lift -- and, if the player is in the same zone and on
     * the same storey and within a hundred units, retires it and ORs byte 17
     * into the <em>low</em> byte of {@code Conditions}. That is the range no
     * switch can reach: switches own bits four to eleven, keys own bits zero to
     * three.
     */
    private int key(GameObject o, int base, int playerZone, int px, int pz,
                    boolean playerInTop, int conditions) {
        lv.data.setS16(base + 14, KEY_SIZE);           // fifteen by fifteen
        lv.data.setS16(base + GRAPHIC_ROOM, lv.data.s16(base + IN_PLAY_ZONE));
        lv.data.setU8(base + WORRY, 0);                // worry cleared

        int top = lv.data.u8(base + OBJ_IN_TOP);
        if (((top != 0 ? 1 : 0) ^ (playerInTop ? 1 : 0)) != 0) {
            return conditions;                          // the storeys differ
        }

        int zone = lv.data.s16(base + IN_PLAY_ZONE);
        if (zone < 0 || zone >= lv.zones.length) {
            return conditions;
        }
        // the floor long shifted right seven, keeping its sign, less sixteen
        // as a word, stored in the height word at four
        int height = (short) ((lv.zone(zone).floorHeight >> 7) - 16);
        lv.data.setS16(base + 4, height);

        if (zone != playerZone) {
            return conditions;                          // not the player's zone
        }
        int pt = lv.data.s16(base);
        if (pt < 0 || pt >= lv.objectPointX.length) {
            return conditions;
        }
        // CheckHit: the squared distance against 100*100
        long dx = (short) (lv.objectPointX[pt] - px);
        long dz = (short) (lv.objectPointZ[pt] - pz);
        if (dx * dx + dz * dz >= (long) REACH * REACH) {
            return conditions;                          // not strictly inside: kept
        }

        lv.data.setS16(base + IN_PLAY_ZONE, -1);        // out of play
        lv.data.setS16(base + GRAPHIC_ROOM, -1);
        o.zone = -1;
        // volume fifty, sample four
        sound.play(Sound.COLLECT, 0, 0, 50, lv.data.u8(base + 1), false);
        int grant = lv.data.u8(base + GRANTS);
        lastGrant = grant;
        keysTaken++;
        return conditions | grant;                      // into the low byte only
    }
}
