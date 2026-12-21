1:/*
2: * Essence - a bukkit plugin
3: * Copyright (C) 2026 Essence contributors
4: *
5: * This program is free software: you can redistribute it and/or modify
6: * it under the terms of the GNU General Public License as published by
7: * the Free Software Foundation, either version 3 of the License, or
8: * (at your option) any later version.
9: *
10: * This program is distributed in the hope that it will be useful,
11: * but WITHOUT ANY WARRANTY; without even the implied warranty of
12: * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
13: * GNU General Public License for more details.
14: *
15: * You should have received a copy of the GNU General Public License
16: * along with this program.  If not, see <http://www.gnu.org/licenses/>.
17: */
18:package dev.essence.core.commands;
19:
20:import dev.essence.core.Essence;
21:import dev.essence.core.Settings;
22:import dev.essence.core.TestTeardown;
24:import dev.essence.legacy.api.TranslatableException;
25:import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
26:import org.bukkit.Location;
27:import org.bukkit.World;
28:import org.bukkit.event.EventHandler;
29:import org.bukkit.event.EventPriority;
30:import org.bukkit.event.Listener;
31:import org.junit.jupiter.api.AfterAll;
32:import org.junit.jupiter.api.AfterEach;
33:import org.junit.jupiter.api.BeforeAll;
34:import org.junit.jupiter.api.BeforeEach;
35:import org.junit.jupiter.api.Test;
36:import org.junit.jupiter.api.TestInstance;
37:import org.mockbukkit.mockbukkit.MockBukkit;
38:import org.mockbukkit.mockbukkit.ServerMock;
39:import org.mockbukkit.mockbukkit.entity.PlayerMock;
40:
41:import java.io.File;
42:import java.util.ArrayList;
43:import java.util.List;
44:
45:import static org.junit.jupiter.api.Assertions.assertEquals;
46:import static org.junit.jupiter.api.Assertions.assertThrows;
47:import static org.junit.jupiter.api.Assertions.assertTrue;
48:
49:/**
50: * Pins that {@code /tpaccept} asks the <b>player who travels</b> for the node of the world they enter, on the plain
51: * {@code /tpa} request.
52: *
53: * <p>{@code Commandtpaccept:92} read {@code !user.isAuthorized("essence.worlds." + requester.getWorld())} — the accepter,
54: * in the requester's world. On a plain {@code /tpa} the requester is the one who moves, and the world they enter is the
55: * accepter's, so that line decided the wrong question twice: an accepter who happened to hold the requester's world
56: * admitted anyone, and an accepter who did not refused an accept they were not making. {@code Commandtpaccept:88}, the
57: * {@code /tpahere} half, asks correctly — there the accepter travels, so {@code user} and {@code requester.getWorld()}
58: * are the mover and the world they enter.</p>
59: *
60: * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so every node is
61: * granted on a real attachment and {@code Essence.TESTING} is cleared while the command runs. The teleport is refused at
62: * {@code PreTeleportEvent}, the seam {@code TpHereRefusalTellsTheOperatorTest} uses, and the listener records who was
63: * about to travel so a case can tell "accepted" from "silently dropped".</p>
64: */
65:@TestInstance(TestInstance.Lifecycle.PER_CLASS)
66:public class TpacceptTpaGateAsksTheTravellingRequesterTest {
67:
68:    private static final String ACCEPTER_WORLD = "tpaAccHere";
69:    private static final String ACCEPTER_NODE = "essence.worlds." + ACCEPTER_WORLD;
70:    private static final String REQUESTER_WORLD = "tpaAccFar";
71:    private static final String REQUESTER_NODE = "essence.worlds." + REQUESTER_WORLD;
72:
73:    private Essence ess;
74:    private ServerMock server;
75:    private World accepterWorld;
76:    private World requesterWorld;
77:    private Commandtpaccept command;
78:    private RecordingTeleports teleports;
79:    private final List<PlayerMock> created = new ArrayList<>();
80:
81:    @BeforeAll
82:    public void loadServerAndPlugin() {
83:        this.server = MockBukkit.mock();
84:        Essence.TESTING = true;
85:        this.ess = MockBukkit.load(Essence.class);
86:
87:        final File userdata = new File(this.ess.getDataFolder(), "userdata");
88:        if (!userdata.exists()) {
89:            userdata.mkdirs();
90:        }
91:
92:        this.accepterWorld = this.server.addSimpleWorld(ACCEPTER_WORLD);
93:        this.requesterWorld = this.server.addSimpleWorld(REQUESTER_WORLD);
94:
95:        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
96:        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);
97:
98:        this.command = new Commandtpaccept();
99:        this.command.setEssence(this.ess);
100:        this.teleports = new RecordingTeleports();
101:        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
102:    }
103:
104:    @AfterAll
105:    public void unloadServerAndPlugin() {
106:        Essence.TESTING = true;
107:        try {
108:            TestTeardown.settleAsyncWork(this.server);
109:        } finally {
110:            MockBukkit.unmock();
111:            Essence.TESTING = false;
112:        }
113:    }
114:
115:    @BeforeEach
116:    public void forgetTeleports() {
117:        this.teleports.clear();
118:    }
119:
120:    @AfterEach
121:    public void resetState() {
122:        Essence.TESTING = true;
123:        for (final PlayerMock player : this.created) {
124:            player.disconnect();
125:        }
126:        this.created.clear();
127:    }
128:
129:    @Test
130:    public void aRequesterWithoutTheAccepterNodeCannotBeAcceptedIn() {
131:        final PlayerMock accepter = this.online("tpaAccHolder", this.accepterWorld, REQUESTER_NODE);
132:        final PlayerMock requester = this.online("tpaAccStuck", this.requesterWorld, "essence.tpa");
133:        this.request(accepter, requester);
134:
135:        final TranslatableException refused = assertThrows(TranslatableException.class,
136:                () -> this.accept(accepter, requester),
137:                "the requester holds no node for " + ACCEPTER_WORLD + " and was let in because the accepter held the "
138:                        + "requester's own world instead");
139:        assertEquals("noPendingRequest", refused.getTlKey(),
140:                "the refusal came back as something other than the refusal answer: " + refused.getTlKey());
141:        assertEquals(0, this.teleports.attempted().size(),
142:                "a teleport was attempted for a requester the gate refused: " + this.teleports.attempted());
143:    }
144:
145:    @Test
146:    public void aRequesterHoldingTheAccepterNodeIsAcceptedIn() throws Exception {
147:        final PlayerMock accepter = this.online("tpaAccBare", this.accepterWorld);
148:        final PlayerMock requester = this.online("tpaAccAllowed", this.requesterWorld, "essence.tpa", ACCEPTER_NODE);
149:        this.request(accepter, requester);
150:
151:        this.accept(accepter, requester);
152:
153:        assertTrue(this.teleports.attempted().contains(requester.getName()),
154:                "the requester holds " + ACCEPTER_NODE + " and the accept was refused, because the gate asked the "
155:                        + "accepter for a world the accepter never enters: attempted " + this.teleports.attempted());
156:    }
157:
158:    /**
159:     * Queues the request the way {@code /tpa} does: a plain request from {@code requester} to {@code accepter}, which
160:     * is the branch whose gate is under test, so the requester is the one who travels.
161:     */
162:    private void request(final PlayerMock accepter, final PlayerMock requester) {
163:        Essence.TESTING = false;
164:        try {
165:            this.ess.getUser(accepter).requestTeleport(this.ess.getUser(requester), false);
166:        } finally {
167:            Essence.TESTING = true;
168:        }
169:    }
170:
171:    private void accept(final PlayerMock accepter, final PlayerMock requester) throws Exception {
172:        Essence.TESTING = false;
173:        try {
174:            this.command.run(this.server, this.ess.getUser(accepter), "tpaccept", new String[]{requester.getName()});
175:        } finally {
176:            Essence.TESTING = true;
177:        }
178:    }
179:
180:    private PlayerMock online(final String name, final World world, final String... nodes) {
181:        final PlayerMock player = this.server.addPlayer(name);
182:        final Location at = world.getSpawnLocation();
183:        world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
184:        player.teleport(at);
185:        for (final String node : nodes) {
186:            player.addAttachment(this.ess, node, true);
187:        }
188:        this.created.add(player);
189:        return player;
190:    }
191:
192:    /**
193:     * Records who was about to travel and refuses the move, so no case depends on a teleport this mock server cannot
194:     * carry through.
195:     */
196:    private static final class RecordingTeleports implements Listener {
197:
198:        private final List<String> attempted = new ArrayList<>();
199:
200:        @EventHandler(priority = EventPriority.LOWEST)
201:        public void onPreTeleport(final PreTeleportEvent event) {
202:            this.attempted.add(event.getTeleportee().getName());
203:            event.setCancelled(true);
204:        }
205:
206:        private List<String> attempted() {
207:            return this.attempted;
208:        }
209:
210:        private void clear() {
211:            this.attempted.clear();
212:        }
213:    }
214:}
