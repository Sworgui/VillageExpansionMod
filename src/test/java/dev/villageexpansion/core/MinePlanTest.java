package dev.villageexpansion.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MinePlanTest {
    private static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private static void addAll(Set<String> cleared, MinePlan.Seg s) {
        for (int c = 0; c < s.len(); c++) {
            for (int[] p : MinePlan.cells(s, c)) {
                cleared.add(key(p[0], p[1], p[2]));
            }
        }
    }

    @Test
    void rampReachesTargetWithAtLeastTwentyBlocksUnderground() {
        // superfície em y=70 (pés da coluna 0 em 71), nível pedido a 20 abaixo
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 50, MinePlan.RUN);
        assertEquals(50, r.hubY());
        assertEquals(22, r.segs().get(0).len(), "71 -> 50 = 22 colunas, direto para o hub");
        assertTrue(71 - r.hubY() >= 20);
        MinePlan.Ramp deeper = MinePlan.ramp(0, 71, 0, 0, 40, MinePlan.RUN);
        assertEquals(24, deeper.segs().get(0).len(), "rampas longas se dividem em trechos de 24 colunas");
        assertEquals(MinePlan.Kind.LANDING, deeper.segs().get(1).kind());
        assertEquals(40, deeper.hubY());
    }

    @Test
    void shortRampEndsDirectlyInHub() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 60, MinePlan.RUN);
        assertEquals(2, r.segs().size());
        assertEquals(MinePlan.Kind.HUB, r.segs().get(1).kind());
        assertEquals(12, r.segs().get(0).len());
    }

    @Test
    void rampIsWideAndTall() {
        MinePlan.Seg s = MinePlan.ramp(0, 71, 0, 0, 50, 24).segs().get(0);
        List<int[]> cells = MinePlan.cells(s, 5);
        assertEquals(MinePlan.WIDTH * MinePlan.HEIGHT, cells.size(), "3 de largura x 4 de altura");
        Set<Integer> ys = new HashSet<>();
        Set<String> xz = new HashSet<>();
        for (int[] p : cells) {
            ys.add(p[1]);
            xz.add(p[0] + "," + p[2]);
        }
        assertEquals(MinePlan.HEIGHT, ys.size(), "pé a teto: " + MinePlan.HEIGHT + " blocos livres");
        assertEquals(MinePlan.WIDTH, xz.size());
    }

    @Test
    void rampIsWalkableStepByStep() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 20, 24);
        List<MinePlan.Seg> segs = r.segs();
        for (int si = 0; si < segs.size(); si++) {
            MinePlan.Seg s = segs.get(si);
            if (s.kind() == MinePlan.Kind.RAMP) {
                for (int c = 0; c < s.len(); c++) {
                    if (c > 0) {
                        assertEquals(1, Math.abs(s.colX(c) - s.colX(c - 1)) + Math.abs(s.colZ(c) - s.colZ(c - 1)));
                        assertEquals(-1, s.colY(c) - s.colY(c - 1), "desce 1 bloco por coluna");
                    }
                }
                if (si > 0) {
                    // a primeira coluna da nova rampa encosta no patamar anterior, 1 bloco abaixo
                    MinePlan.Seg land = segs.get(si - 1);
                    boolean adjacent = false;
                    for (int c = 0; c < land.len(); c++) {
                        for (int w = -1; w <= 1; w++) {
                            int lat = MinePlan.left(land.dir());
                            int lx = land.colX(c) + MinePlan.DX[lat] * w;
                            int lz = land.colZ(c) + MinePlan.DZ[lat] * w;
                            if (Math.abs(lx - s.x()) + Math.abs(lz - s.z()) == 1 && s.y() == land.y() - 1) {
                                adjacent = true;
                            }
                        }
                    }
                    assertTrue(adjacent, "rampa " + si + " precisa encostar no patamar");
                }
            }
        }
        assertNotNull(r);
    }

    @Test
    void rampAndLandingCellsNeverOverlap() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, -50, 24);
        Set<String> seen = new HashSet<>();
        for (MinePlan.Seg s : r.segs()) {
            for (int c = 0; c < s.len(); c++) {
                for (int[] p : MinePlan.cells(s, c)) {
                    assertTrue(seen.add(key(p[0], p[1], p[2])), "célula repetida " + key(p[0], p[1], p[2]));
                }
            }
        }
        assertTrue(r.segs().size() >= 10, "rampa profunda tem várias curvas");
    }

    @Test
    void everySegmentIsReachableFromAnAlreadyOpenCell() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 40, 24);
        Set<String> cleared = new HashSet<>();
        boolean first = true;
        for (MinePlan.Seg s : r.segs()) {
            int[] b = MinePlan.backCell(s, first);
            if (!first) {
                assertTrue(cleared.contains(key(b[0], b[1], b[2])), "sem acesso a " + s.kind());
            }
            addAll(cleared, s);
            first = false;
        }
        for (int k = 0; k < MinePlan.PER_ROUND * 3; k++) {
            MinePlan.Seg c = MinePlan.corridor(k, r.hubX(), r.hubY(), r.hubZ(), r.hubDir());
            int[] b = MinePlan.backCell(c, false);
            assertTrue(cleared.contains(key(b[0], b[1], b[2])), "corredor " + k + " sem acesso");
            addAll(cleared, c);
        }
    }

    @Test
    void corridorsNeverOverlapAcrossRoundsOrWithRampAndNextLevel() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 1, 40, 24);
        Set<String> seen = new HashSet<>();
        for (MinePlan.Seg s : r.segs()) {
            for (int c = 0; c < s.len(); c++) {
                for (int[] p : MinePlan.cells(s, c)) {
                    assertTrue(seen.add(key(p[0], p[1], p[2])));
                }
            }
        }
        for (int k = 0; k < MinePlan.PER_ROUND * 4; k++) {
            MinePlan.Seg c = MinePlan.corridor(k, r.hubX(), r.hubY(), r.hubZ(), r.hubDir());
            assertEquals(r.hubY(), c.y());
            for (int col = 0; col < c.len(); col++) {
                for (int[] p : MinePlan.cells(c, col)) {
                    assertTrue(seen.add(key(p[0], p[1], p[2])), "corredor " + k + " sobrepõe em " + key(p[0], p[1], p[2]));
                }
            }
        }
        // próximo nível: rampa que continua a partir do hub, mais fundo
        int d = r.hubDir();
        MinePlan.Ramp deeper = MinePlan.ramp(r.hubX() + MinePlan.DX[d] * 2, r.hubY() - 1,
                r.hubZ() + MinePlan.DZ[d] * 2, d, -20, 24);
        for (MinePlan.Seg s : deeper.segs()) {
            for (int col = 0; col < s.len(); col++) {
                for (int[] p : MinePlan.cells(s, col)) {
                    assertTrue(seen.add(key(p[0], p[1], p[2])), "nível mais fundo sobrepõe em " + key(p[0], p[1], p[2]));
                }
            }
        }
    }

    @Test
    void branchesAttachToTheirSpine() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 40, 24);
        for (int k = 0; k < MinePlan.PER_ROUND * 3; k++) {
            int sp = MinePlan.spineOf(k);
            if (sp < 0) {
                assertTrue(k % MinePlan.PER_ROUND < 2);
                continue;
            }
            MinePlan.Seg spine = MinePlan.corridor(sp, r.hubX(), r.hubY(), r.hubZ(), r.hubDir());
            MinePlan.Seg br = MinePlan.corridor(k, r.hubX(), r.hubY(), r.hubZ(), r.hubDir());
            int col = MinePlan.branchColumn(k);
            int[] b = MinePlan.backCell(br, false);
            // a célula anterior do ramal é uma célula lateral da coluna de ligação da espinha
            int lat = MinePlan.left(spine.dir());
            boolean ok = false;
            for (int w = -1; w <= 1; w++) {
                if (b[0] == spine.colX(col) + MinePlan.DX[lat] * w && b[2] == spine.colZ(col) + MinePlan.DZ[lat] * w) {
                    ok = true;
                }
            }
            assertTrue(ok, "ramal " + k + " não encosta na espinha " + sp);
        }
    }

    @Test
    void supportsEveryFourthColumnWithPostsAndBeam() {
        MinePlan.Seg s = MinePlan.corridor(0, 0, 40, 0, 0);
        int frames = 0;
        for (int c = 0; c < s.len(); c++) {
            List<MinePlan.Feat> f = MinePlan.features(s, c);
            long posts = f.stream().filter(x -> x.type() == MinePlan.FType.POST).count();
            long beams = f.stream().filter(x -> x.type() == MinePlan.FType.BEAM).count();
            if (c % 4 == 2) {
                assertEquals(2 * (MinePlan.HEIGHT - 1), (int) posts, "dois pilares do piso até embaixo da viga");
                assertEquals(3, beams);
                frames++;
            } else {
                assertEquals(0, posts);
                assertEquals(0, beams);
            }
        }
        assertEquals(6, frames);
    }

    @Test
    void torchesLightRampsAndCorridors() {
        MinePlan.Seg ramp = MinePlan.ramp(0, 71, 0, 0, 40, 24).segs().get(0);
        int torches = 0;
        for (int c = 0; c < ramp.len(); c++) {
            torches += (int) MinePlan.features(ramp, c).stream().filter(x -> x.type() == MinePlan.FType.TORCH).count();
        }
        assertTrue(torches >= 3, "rampa de 24 colunas precisa de pelo menos 3 tochas");
        MinePlan.Seg cor = MinePlan.corridor(0, 0, 40, 0, 0);
        int ct = 0;
        for (int c = 0; c < cor.len(); c++) {
            ct += (int) MinePlan.features(cor, c).stream().filter(x -> x.type() == MinePlan.FType.TORCH).count();
        }
        assertTrue(ct >= 3);
    }

    @Test
    void chestsAreScatteredInCorridorsOnly() {
        MinePlan.Seg cor = MinePlan.corridor(0, 0, 40, 0, 0);
        int chests = 0;
        for (int c = 0; c < cor.len(); c++) {
            chests += (int) MinePlan.features(cor, c).stream().filter(x -> x.type() == MinePlan.FType.CHEST).count();
        }
        assertEquals(1, chests, "corredor de 24 colunas: só a coluna 9 tem baú");
    }

    @Test
    void featuresStayInsideClearedVolumeAndDoNotCollide() {
        MinePlan.Ramp r = MinePlan.ramp(0, 71, 0, 0, 40, 24);
        List<MinePlan.Seg> all = new ArrayList<>(r.segs());
        for (int k = 0; k < MinePlan.PER_ROUND * 2; k++) {
            all.add(MinePlan.corridor(k, r.hubX(), r.hubY(), r.hubZ(), r.hubDir()));
        }
        for (MinePlan.Seg s : all) {
            Set<String> cells = new HashSet<>();
            for (int c = 0; c < s.len(); c++) {
                for (int[] p : MinePlan.cells(s, c)) {
                    cells.add(key(p[0], p[1], p[2]));
                }
            }
            Set<String> floor = new HashSet<>();
            for (int c = 0; c < s.len(); c++) {
                for (int[] p : MinePlan.shell(s, c)) {
                    floor.add(key(p[0], p[1], p[2]));
                }
            }
            Set<String> used = new HashSet<>();
            for (int c = 0; c < s.len(); c++) {
                for (MinePlan.Feat f : MinePlan.features(s, c)) {
                    String k = key(f.x(), f.y(), f.z());
                    if (f.type() == MinePlan.FType.SLEEPER) {
                        // dormente é piso: fica na casca, logo abaixo do túnel
                        assertTrue(floor.contains(k), "dormente fora do piso");
                        assertFalse(cells.contains(k), "dormente não invade o espaço livre");
                        assertEquals(s.colY(0) - 1, f.y(), "dormente no nível do piso");
                    } else {
                        assertTrue(cells.contains(k), s.kind() + " feat fora do volume");
                    }
                    assertTrue(used.add(k), "elementos colidem");
                }
            }
        }
    }

    @Test
    void shellWrapsTheTunnelWithoutTouchingTheOpenSpace() {
        MinePlan.Seg s = MinePlan.corridor(0, 0, 40, 0, 0);
        for (int c = 0; c < 6; c++) {
            Set<String> open = new HashSet<>();
            for (int[] p : MinePlan.cells(s, c)) {
                open.add(p[0] + "/" + p[1] + "/" + p[2]);
            }
            List<int[]> shell = MinePlan.shell(s, c);
            assertEquals(2 * MinePlan.HEIGHT + 2 * MinePlan.WIDTH, shell.size(), "duas paredes, piso e teto");
            for (int[] p : shell) {
                assertFalse(open.contains(p[0] + "/" + p[1] + "/" + p[2]),
                        "a casca nunca invade o espaço livre do túnel");
            }
        }
    }

    @Test
    void shellSitsRightAgainstTheTunnel() {
        MinePlan.Seg s = MinePlan.corridor(0, 0, 40, 0, 0);
        List<int[]> cells = MinePlan.cells(s, 3);
        for (int[] p : MinePlan.shell(s, 3)) {
            boolean touches = false;
            for (int[] q : cells) {
                if (Math.abs(p[0] - q[0]) + Math.abs(p[1] - q[1]) + Math.abs(p[2] - q[2]) == 1) {
                    touches = true;
                    break;
                }
            }
            assertTrue(touches, "cada bloco da casca encosta no túnel");
        }
    }

    @Test
    void turnKeepsAThreeByThreeLandingAndChangesDirection() {
        // rampa indo para leste, desviando para o sul por causa de um rio subterrâneo
        MinePlan.Ramp t = MinePlan.turn(10, 60, 0, 1, 40, 24);
        MinePlan.Seg land = t.segs().get(0);
        assertEquals(MinePlan.Kind.LANDING, land.kind(), "a curva começa com um patamar");
        assertEquals(3, land.len(), "patamar de 3 colunas (3x3 de piso)");
        assertEquals(60, land.colY(0));
        assertEquals(60, land.colY(2), "o patamar é plano");
        assertEquals(1, land.dir(), "o patamar já sai na direção nova");
        assertEquals(10, land.x(), "começa colado na última coluna escavada");
        assertEquals(1, land.z());
        MinePlan.Seg next = t.segs().get(1);
        assertEquals(MinePlan.Kind.RAMP, next.kind());
        assertEquals(1, next.dir(), "a rampa continua na direção nova");
        assertTrue(next.y() < 60, "e continua descendo");
        assertTrue(t.hubY() <= 40, "chega à profundidade pedida");
    }

    @Test
    void turnAtTargetDepthStopsAtTheLanding() {
        MinePlan.Ramp t = MinePlan.turn(10, 41, 0, 1, 40, 24);
        assertEquals(1, t.segs().size(), "já estava fundo: só o patamar");
        assertEquals(MinePlan.Kind.LANDING, t.segs().get(0).kind());
    }

    @Test
    void cellOrderIsTopDownCenterFirst() {
        MinePlan.Seg s = MinePlan.corridor(0, 0, 40, 0, 0);
        List<int[]> cells = MinePlan.cells(s, 4);
        assertEquals(40 + MinePlan.HEIGHT - 1, cells.get(0)[1], "começa pelo teto");
        assertEquals(40, cells.get(cells.size() - 1)[1], "termina no piso");
        assertEquals(s.colX(4), cells.get(0)[0]);
        assertEquals(s.colZ(4), cells.get(0)[2]);
        assertNotNull(cells.get(1));
    }
}
