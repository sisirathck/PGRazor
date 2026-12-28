package dev.pgrazor;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** A failed pending save must never make reload replace live choices with an older disk snapshot. */
public final class ControlSettingsReloadTest {
    private static void verifyDefaultSpawn(android.app.Application app, Method loadSettings) throws Exception {
        if (!Control.defaultSpawnLabel().startsWith("Shinjuku")) throw new AssertionError("Missing legacy spawn default");
        Method loadState = Control.class.getDeclaredMethod("loadState", android.app.Application.class);
        loadState.setAccessible(true);
        java.nio.file.Path file = new java.io.File(app.getFilesDir(), AccountProfiles.LOCATION_FILE).toPath();
        java.nio.file.Files.write(file, "1|18.99|72.82|9.3|42|true".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Control.setDefaultSpawnCoordinates("-33.8568, 151.2153");
        loadSettings.invoke(null, app);
        if (!"-33.8568, 151.2153".equals(Control.defaultSpawnCoordinates()))
            throw new AssertionError("Spawn override did not persist");
        for (String bad : new String[]{"", "NaN, 0", "90.01, 0", "0, -180.01", "1, 2, 3"}) {
            try {
                Control.setDefaultSpawnCoordinates(bad);
                throw new AssertionError("Invalid spawn accepted: " + bad);
            } catch (IllegalArgumentException expected) { }
        }
        loadState.invoke(null, app);
        if (Control.engine.latitude != 18.99 || Control.engine.longitude != 72.82 || Control.engine.bearing != 42)
            throw new AssertionError("Spawn override replaced the saved location");
        java.nio.file.Files.delete(file);
        loadState.invoke(null, app);
        if (Control.engine.latitude != -33.8568 || Control.engine.longitude != 151.2153 || Control.engine.enabled)
            throw new AssertionError("Missing location did not start stationary at the configured spawn");
        Control.resetDefaultSpawnCoordinates();
        if (Control.engine.latitude != -33.8568) throw new AssertionError("Reset moved the current location");
        loadSettings.invoke(null, app);
        if (!Control.defaultSpawnLabel().startsWith("Shinjuku")) throw new AssertionError("Shinjuku reset did not persist");
        java.nio.file.Files.write(file, "damaged".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        loadState.invoke(null, app);
        if (Control.engine.latitude != 35.693840 || Control.engine.longitude != 139.703549)
            throw new AssertionError("Damaged location did not fall back to Shinjuku");
    }

    private static void verifyBuiltInFavorites(android.app.Application app) throws Exception {
        String[] ids = {"shinjuku", "ikebukuro", "osaka", "ueno-akihabara", "umeda", "shibuya",
                "minato-mirai", "shijo-kawaramachi", "osaka-castle", "fukuoka-parks", "sendai", "nakajima", "nagasaki"};
        double[][] coordinates = {{35.6896, 139.7004}, {35.72912, 139.71914}, {34.665295, 135.501589},
                {35.707327, 139.774847}, {34.7009694, 135.496444}, {35.65950, 139.70056},
                {35.4573, 139.6329}, {35.003750, 135.769306}, {34.687378, 135.525844},
                {33.5868971, 130.3815658}, {38.2610, 140.8716}, {43.047346, 141.354378}, {32.740778, 129.868361}};
        String profile = AccountProfiles.profile;
        try {
            SavedPlaces original = new SavedPlaces(app);
            SavedPlaces.Entry custom = new SavedPlaces.Entry("Osaka", 1, 2);
            original.add(custom);
            java.util.List<SavedPlaces.Entry> customs = new java.util.ArrayList<>();
            customs.add(custom);
            for (int i = 1; i < SavedPlaces.LIMIT; i++) {
                SavedPlaces.Entry entry = new SavedPlaces.Entry("Place " + i, i, -i);
                original.add(entry);
                customs.add(entry);
            }
            SavedPlaces.Snapshot first = original.read();
            if (first.savedCount != SavedPlaces.LIMIT || first.entries.size() != SavedPlaces.LIMIT + ids.length)
                throw new AssertionError("Built-ins must coexist with a full library and existing names");
            for (int i = 0; i < ids.length; i++) {
                SavedPlaces.Entry entry = first.entries.get(i);
                if (!entry.builtIn() || !entry.id.equals("pgrazor:builtin:" + ids[i])
                        || entry.latitude != coordinates[i][0] || entry.longitude != coordinates[i][1])
                    throw new AssertionError("Incorrect built-in at rank " + (i + 1));
            }
            for (int i = 0; i < customs.size(); i++) {
                SavedPlaces.Entry saved = first.entries.get(ids.length + i), expected = customs.get(i);
                if (!saved.id.equals(expected.id) || !saved.name.equals(expected.name)
                        || saved.latitude != expected.latitude || saved.longitude != expected.longitude)
                    throw new AssertionError("Saved favorite changed at index " + i);
            }
            if (original.remove(first.entries.get(0).id) || !original.rename(custom.id, "My Osaka"))
                throw new AssertionError("Only saved favorites should be mutable");
            if (!new SavedPlaces(app).read().entries.get(ids.length).name.equals("My Osaka"))
                throw new AssertionError("Saved favorite edit did not persist");
            AccountProfiles.profile = "fresh-favorites";
            SavedPlaces.Snapshot second = new SavedPlaces(app).read();
            if (second.savedCount != 0 || second.entries.size() != ids.length)
                throw new AssertionError("A separate profile must get all built-ins");
            for (int i = 0; i < ids.length; i++) {
                SavedPlaces.Entry entry = second.entries.get(i), expected = first.entries.get(i);
                if (!entry.builtIn() || !entry.id.equals(expected.id) || entry.latitude != expected.latitude
                        || entry.longitude != expected.longitude)
                    throw new AssertionError("Separate profile differs at rank " + (i + 1));
            }
        } finally {
            AccountProfiles.profile = profile;
        }
    }

    private static void verifyImportDuringManagerSave(android.app.Application app) throws Exception {
        CountDownLatch managerLocked = new CountDownLatch(1);
        CountDownLatch allowSave = new CountDownLatch(1);
        FutureTask<Void> save = new FutureTask<>(() -> {
            synchronized (AutomationManager.class) {
                managerLocked.countDown();
                if (!allowSave.await(2, TimeUnit.SECONDS)) throw new AssertionError("Import did not reach manager reset");
                AutomationManager.setAutoAreaCatchRadiusM(27);
            }
            return null;
        });
        Thread manager = new Thread(save, "test-manager-save");
        manager.setDaemon(true);
        FutureTask<Void> restore = new FutureTask<>(() -> {
            Properties incoming = new Properties();
            incoming.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M, "39");
            Control.importSettings(app, incoming, 9.3);
            return null;
        });
        Thread importer = new Thread(restore, "test-settings-import");
        importer.setDaemon(true);

        manager.start();
        try {
            if (!managerLocked.await(2, TimeUnit.SECONDS)) throw new AssertionError("Manager did not enter monitor");
            importer.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            ThreadInfo blocked;
            do {
                blocked = ManagementFactory.getThreadMXBean().getThreadInfo(importer.getId());
                if (blocked != null && blocked.getLockOwnerId() == manager.getId()) break;
                Thread.yield();
            } while (System.nanoTime() < deadline && !restore.isDone());
            if (blocked == null || blocked.getLockOwnerId() != manager.getId()) {
                if (restore.isDone()) restore.get();
                throw new AssertionError("Import did not reach the manager reset while the monitor was held");
            }
        } finally {
            allowSave.countDown();
        }
        save.get(2, TimeUnit.SECONDS);
        restore.get(2, TimeUnit.SECONDS);
        Control.flushSettings(5000);

        Properties saved = new Properties();
        try (java.io.FileInputStream in = new java.io.FileInputStream(new java.io.File(app.getFilesDir(), "pgrazor-settings-v1.properties"))) {
            saved.load(in);
        }
        if (AutomationManager.savedAutoAreaCatchRadiusM() != 39
                || !"39".equals(saved.getProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M))) {
            throw new AssertionError("A save during reload must preserve the imported setting in memory and on disk");
        }
    }

    public static void main(String[] args) throws Exception {
        android.app.Application app=new android.app.Application() {
            public java.io.File getFilesDir(){return new java.io.File(args[0]);}
        };
        Method load=Control.class.getDeclaredMethod("loadSettings",android.app.Application.class);
        if(Control.settingsScalePercent()!=100)throw new AssertionError("Settings must default to 100%");
        if(!Control.gymRepeatEnabled())throw new AssertionError("Gym repeat should default on");
        if(!Control.raidPremiumCatch())throw new AssertionError("Raid premium catch should default on");
        if(!Control.transferHatchedEnabled())throw new AssertionError("Apply for hatched eggs should default on");
        if(Control.incenseBirdAuto())throw new AssertionError("Galarian bird auto-catch should default off");
        if(!Control.localTimeOverlay())throw new AssertionError("Local clock should default on");
        if(Control.vgpStatusOverlay())throw new AssertionError("VGP status overlay should default off");
        load.setAccessible(true); load.invoke(null,app);
        verifyDefaultSpawn(app, load);
        verifyBuiltInFavorites(app);
        Control.setIncenseBirdAuto(true);
        load.invoke(null,app);
        if(!Control.incenseBirdAuto())throw new AssertionError("Saved bird auto-catch opt-in lost on reload");
        Control.setGymRepeatEnabled(true);
        Control.setRaidPremiumCatch(true);
        Control.setLocalTimeOverlay(true);
        if(!"true".equals(Control.exportSettings().getProperty("localTimeOverlay")))
            throw new AssertionError("Export missed local clock toggle");
        if(!"true".equals(Control.exportSettings().getProperty("gymRepeatEnabled")))
            throw new AssertionError("Export missed gym repeat toggle");
        if(!"true".equals(Control.exportSettings().getProperty("raidPremiumCatch")))
            throw new AssertionError("Export missed raid premium catch toggle");
        if(!"true".equals(Control.exportSettings().getProperty("autoTransferHatched")))
            throw new AssertionError("Export missed apply for hatched eggs toggle");
        Control.setBattleOptions(111); Control.setBattleOptions(981);
        if(!"981".equals(Control.exportSettings().getProperty("battleOptions")))
            throw new AssertionError("Export missed latest queued choice");
        Control.setAutoBerry(705); Control.setBattleOptions(2);
        java.util.Properties incoming=new java.util.Properties();
        incoming.setProperty("localTimeOverlay","false");
        incoming.setProperty("vgpStatusOverlay","false");
        incoming.setProperty("idleWalking","false"); incoming.setProperty("battleOptions","5"); incoming.setProperty("autoBerry","701"); incoming.setProperty("gymRepeatEnabled","false"); incoming.setProperty("raidPremiumCatch","false"); incoming.setProperty("autoTransferHatched","false");
        Control.importSettings(app,incoming,9.3); Control.flushSettings(5000);
        if(!Control.incenseBirdAuto())throw new AssertionError("Partial import overwrote an existing opt-in");
        // Reload a complete profile saved before the bird option was introduced.
        java.util.Properties legacy=Control.exportSettings();
        legacy.remove("incenseBirdAuto");
        Field writer=Control.class.getDeclaredField("settingsWriter"); writer.setAccessible(true);
        ((SettingsWriter)writer.get(null)).submit(legacy);
        load.invoke(null,app);
        if(Control.incenseBirdAuto())throw new AssertionError("Profile without bird preference should use manual throws");
        if(Control.idleWalking())throw new AssertionError("Idle walking import did not apply false");
        if(Control.gymRepeatEnabled())throw new AssertionError("Gym repeat import did not apply false");
        if(Control.raidPremiumCatch())throw new AssertionError("Raid premium catch import did not apply false");
        if(Control.transferHatchedEnabled())throw new AssertionError("Apply for hatched eggs import did not apply false");
        if(Control.localTimeOverlay())throw new AssertionError("Local clock import did not apply false");
        if(Control.vgpStatusOverlay())throw new AssertionError("VGP status overlay import did not apply false");
        if(Control.battleOptions()!=5 || Control.autoBerry()!=701 || Control.vgpEnabled())
            throw new AssertionError("Import ordering, legacy berry migration or VGP OFF changed");
        if(!"5".equals(Control.exportSettings().getProperty("battleOptions")))
            throw new AssertionError("A queued snapshot overwrote imported choices");
        // Evolve before transferring: a corrupt persisted mode must fail safe and disable the feature on reload.
        Control.setAutoTransferEnabled(true);
        Control.setEvolveTransferEnabled(true); Control.setEvolveTransferMode(1); Control.setEvolveTransferStages(2); Control.setEvolveTransferSpecies("1,4,25");
        if(!Control.evolveTransferEnabled()||Control.evolveTransferMode()!=1||Control.evolveTransferStages()!=2||!Control.evolveTransferSpecies().equals("1,4,25"))
            throw new AssertionError("Evolve-before-transfer choices not applied before import");
        java.util.Properties corruptEvolve=new java.util.Properties(); corruptEvolve.setProperty("evolveTransferMode","9");
        Control.importSettings(app,corruptEvolve,9.3); Control.flushSettings(5000);
        if(Control.autoTransferEnabled()||Control.evolveTransferEnabled()||Control.evolveTransferMode()!=0||Control.evolveTransferStages()!=2||!Control.evolveTransferSpecies().equals("1,4,25"))
            throw new AssertionError("Corrupt evolve-transfer mode did not fail safe to disabled on reload");
        // Backups from before costume had its own option: "event / costume" on keeps both, off keeps neither.
        java.util.Properties oldProtect=new java.util.Properties(); oldProtect.setProperty("transferProtect","127");
        Control.importSettings(app,oldProtect,9.3); Control.flushSettings(5000);
        // ...and backups from before Keep shadow Pokemon (bit 256) keep shadows.
        if(Control.transferProtect()!=2047)throw new AssertionError("Old event/costume choice did not keep costumes, shadows and Max Pokemon");
        oldProtect.setProperty("transferProtect","123");
        Control.importSettings(app,oldProtect,9.3); Control.flushSettings(5000);
        if(Control.transferProtect()!=(123|256|1536))throw new AssertionError("Old event/costume off turned costume keeping on");
        // A current backup keeps the two choices apart, and the choice survives a reload.
        oldProtect.setProperty("transferProtect","4"); oldProtect.setProperty("transferProtectSplit","1");
        Control.importSettings(app,oldProtect,9.3); Control.flushSettings(5000);
        if(Control.transferProtect()!=(4|256|1536))throw new AssertionError("Backup from before Keep shadow did not keep shadows");
        oldProtect.setProperty("transferProtectShadow","1");
        Control.importSettings(app,oldProtect,9.3); Control.flushSettings(5000);
        if(Control.transferProtect()!=(4|1536))throw new AssertionError("Backup from before Keep Dynamax/Gigantamax did not keep them");
        oldProtect.setProperty("transferProtectMax","1");
        Control.importSettings(app,oldProtect,9.3); Control.flushSettings(5000);
        load.invoke(null,app);
        if(Control.transferProtect()!=4)throw new AssertionError("Event-only protection was not preserved");
        // Importing an old single-trigger backup on top of current settings must convert the old limit and activate it.
        java.util.Properties oldTrigger=new java.util.Properties();
        oldTrigger.setProperty("vgpTriggerEnabled","true");
        oldTrigger.setProperty("vgpTriggerMetric","1");
        oldTrigger.setProperty("vgpTriggerWindow","0");
        oldTrigger.setProperty("vgpTriggerOff","300");
        oldTrigger.setProperty("vgpTriggerOn","200");
        Control.importSettings(app,oldTrigger,9.3); Control.flushSettings(5000);
        load.invoke(null,app);
        java.util.Properties afterTrigger=Control.exportSettings();
        if(!"true".equals(afterTrigger.getProperty("vgpTriggerEnabled"))
            || !"true".equals(afterTrigger.getProperty("vgpTriggerCatchesHourEnabled"))
            || !"300".equals(afterTrigger.getProperty("vgpTriggerCatchesHourOff"))
            || !"200".equals(afterTrigger.getProperty("vgpTriggerCatchesHourOn"))
            || !"false".equals(afterTrigger.getProperty("vgpTriggerEncountersDayEnabled"))
            || afterTrigger.containsKey("vgpTriggerMetric"))
            throw new AssertionError("Old VGP+ trigger backup did not migrate on import: "+afterTrigger);
        // Joystick radius: min/max/auto persist, and out-of-range or corrupt persisted values fall back to default (0 / UI scale).
        for(int validRadius:new int[]{32,96,0}){
            java.util.Properties radiusProps=new java.util.Properties();
            radiusProps.setProperty("joystickRadius",String.valueOf(validRadius));
            Control.importSettings(app,radiusProps,9.3); Control.flushSettings(5000);
            if(Control.joystickRadius()!=validRadius)throw new AssertionError("Valid joystick radius failed to reload: "+validRadius);
        }
        for(String badRadius:new String[]{"-1","31","97","120","abc",""}){
            Control.setJoystickRadius(96); Control.flushSettings(5000);
            java.util.Properties badProps=new java.util.Properties();
            badProps.setProperty("joystickRadius",badRadius);
            Control.importSettings(app,badProps,9.3); Control.flushSettings(5000);
            if(Control.joystickRadius()!=0||!Control.joystickScalesWithUi()||Control.effectiveJoystickRadius()!=56)
                throw new AssertionError("Bad joystick radius did not fall back to default: "+badRadius);
        }
        Control.importSettings(app,new java.util.Properties(),100);
        if(Control.engine.speedKmh!=100)throw new AssertionError("Custom speed lost on import");
        for(double preset:new double[]{0,9.3,16,30,0}){
            if(Control.cycleWalkSpeed()!=preset)throw new AssertionError("Unexpected quick speed, expected "+preset);
        }
        Control.setDarkTheme(false); Control.flushSettings(5000);
        Object original=writer.get(null);
        writer.set(null,new SettingsWriter(Runnable::run,p->{throw new IOException("disk unavailable");},e->{}));
        try {
            Control.setDarkTheme(true);
            load.invoke(null,app);
            if(!Control.darkTheme())throw new AssertionError("Failed save allowed stale settings reload");
        } finally { writer.set(null,original); }
        verifyImportDuringManagerSave(app);
        System.out.println("PASS: export/import ordering, migration, evolve-transfer corrupt-config fail-safe and failed-save reload isolation");
    }
}
