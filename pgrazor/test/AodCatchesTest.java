package dev.pgrazor;

public final class AodCatchesTest {
    public static void main(String[] args) throws Exception {
        AodCatches data = new AodCatches();
        String facts = "\"dex\":25,\"cp\":530,\"iv\":[15,14,13],\"shiny\":true";
        String id = "18446744073709551614";
        String caught = "{\"caughtId\":\"" + id + "\"," + facts + "}";
        String transfer = "{\"id\":\"" + id + "\"}";
        data.add(caught, 1);
        data.add(caught, 2);
        assert data.size() == 1 && data.recent(true, false, 400).length == 1;
        data.transfer("transfer-requested", transfer);
        assert data.recent(false, false, 400).length == 1 && "pending".equals(data.recent(false, false, 400)[0].state);
        data.transfer("transfer-error", transfer);
        assert data.recent(false, false, 400).length == 1 && "unconfirmed".equals(data.recent(false, false, 400)[0].state);
        data.transfer("transfer-confirmed", transfer);
        data.transfer("transfer-kept", transfer);
        assert data.recent(true, false, 400).length == 1 && "transferred".equals(data.recent(true, false, 400)[0].state);
        assert data.size() == 1;
        data.transfer("aod-transfer", "{\"id\":\"2\",\"state\":\"transferred\"}");
        data.add("{\"caughtId\":\"2\"," + facts + "}", 3);
        assert data.recent(false, false, 400).length == 2 && "transferred".equals(data.recent(false, false, 400)[0].state);
        data.encounter("{\"eid\":\"9\"," + facts + "}", 4);
        data.addFled("{\"eid\":\"9\"}", 5);
        data.addFled("{\"eid\":\"9\"}", 6);
        data.addFled("{\"eid\":\"10\",\"dex\":4}", 7);
        AodCatches.Notice[] rows = data.recent(false, true, 400);
        assert rows.length == 2 && rows[0].dex == 4 && rows[0].sum == -1;
        assert rows[1].sum == 42 && rows[1].cp == 530 && rows[1].shiny;
        assert data.recent(true, true, 400).length == 1;
        assert data.size() == 2;
        // A later success resolves the breakaway, even after transfer and a late duplicate.
        data.add("{\"caughtId\":\"3\",\"eid\":\"9\"," + facts + "}", 8);
        data.transfer("transfer-confirmed", "{\"id\":\"3\"}");
        data.addFled("{\"eid\":\"9\"}", 9);
        assert data.recent(false, true, 400).length == 1;
        assert data.recent(false, false, 400).length == 3 && "transferred".equals(data.recent(false, false, 400)[0].state);
        data.add("{\"caughtId\":\"4\"," + facts + "}", 10);
        data.addFled("{\"eid\":\"12\"," + facts + "}", 11);
        data.addFled("{\"eid\":\"14\"," + facts + "}", 12);
        data.caughtEncounter("14");
        org.json.JSONObject saved = new org.json.JSONObject();
        new AodCatches.Snapshot(data).write(saved);
        assert !saved.toString().contains("caughtId") && !saved.toString().contains("eid");
        java.io.File dir = java.nio.file.Files.createTempDirectory("aod-archive").toFile();
        java.io.File first = new java.io.File(dir, "100-" + java.util.UUID.randomUUID() + ".json");
        java.io.File second = new java.io.File(dir, "200-" + java.util.UUID.randomUUID() + ".json");
        try {
            AodArchive.write(first, saved);
            AodArchive.write(second, saved);
            AodArchive.write(first, saved);
            assert AodArchive.list(dir).length == 2;
            assert AodArchive.list(dir)[0].equals(second);
            AodCatches restored = AodCatches.restore(AodArchive.read(first));
            assert restored.recent(false, false, 400).length == 4;
            assert restored.size() == 4;
            assert restored.recent(true, false, 400)[0].cp == 530;
            assert "transferred".equals(restored.recent(true, false, 400)[1].state);
            assert restored.recent(false, true, 400).length == 2;
            assert restored.recent(true, true, 400)[0].sum == 42;
            assert restored.recent(false, true, 400)[1].dex == 4;
            java.io.File sw = new java.io.File(dir, "switch.json");
            long now = 1_000_000L;
            AodArchive.write(sw, new org.json.JSONObject().put("profile", "acct-b").put("mode", 2).put("time", now));
            assert AodArchive.takeSwitch(sw, "acct-a", now + 1000) == null && !sw.exists();
            AodArchive.write(sw, new org.json.JSONObject().put("profile", "acct-b").put("mode", 2).put("time", now));
            assert AodArchive.takeSwitch(sw, "acct-b", now + 6 * 60_000L) == null && !sw.exists();
            AodArchive.write(sw, new org.json.JSONObject().put("profile", "acct-b").put("mode", 3).put("time", now));
            assert AodArchive.takeSwitch(sw, "acct-b", now + 1000) == null && !sw.exists();
            AodArchive.write(sw, new org.json.JSONObject().put("profile", "acct-b").put("mode", 2).put("time", now));
            AodArchive.SwitchView legacy = AodArchive.takeSwitch(sw, "acct-b", now + 1000);
            assert legacy.mode == 2 && !legacy.pureBlack && !sw.exists();
            for (int mode : new int[] {1, 2}) {
                AodArchive.write(sw, new org.json.JSONObject().put("profile", "acct-b").put("mode", mode)
                    .put("pureBlack", true).put("time", now));
                AodArchive.SwitchView black = AodArchive.takeSwitch(sw, "acct-b", now + 1000);
                assert black.mode == mode && black.pureBlack && !sw.exists();
                Control.setPowerMode(black.mode);
                Control.setPureBlackAod(black.pureBlack);
                assert Control.powerMode() == mode && Control.pureBlackAod();
                Control.setPowerMode(0);
                assert !Control.pureBlackAod();
            }
            assert AodArchive.takeSwitch(sw, "acct-b", now + 1000) == null;
        } finally {
            java.nio.file.Files.deleteIfExists(first.toPath());
            java.nio.file.Files.deleteIfExists(second.toPath());
            java.nio.file.Files.deleteIfExists(new java.io.File(dir, "switch.json").toPath());
            java.nio.file.Files.deleteIfExists(dir.toPath());
        }
        data.reset();
        assert data.size() == 0 && data.recent(false, true, 400).length == 0;
    }
}
