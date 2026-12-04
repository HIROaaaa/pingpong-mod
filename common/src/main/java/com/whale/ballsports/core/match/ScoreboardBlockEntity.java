package com.whale.ballsports.core.match;

import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.block.GiantPingPongTableBlock;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.pingpong.block.PingPongTableBlock;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 记分牌方块实体：权威保存并同步正式乒乓球赛状态，支持：
 * - 单打 / 双打（严格遵循 ITFF 11 分制、10 平后每球换发、双打发球对角线与轮流击球）；
 * - 无规则大乱斗模式（支持 A/B 队无限人数混编 50v50+、按半场批量绑定、可选 11/21/50 目标分、取消轮转限制）。
 */
public class ScoreboardBlockEntity extends BlockEntity implements NamedScreenHandlerFactory {

	public static final int PHASE_WAITING = 0;
	public static final int PHASE_PLAYING = 1;
	public static final int PHASE_MATCH_OVER = 2;
	public static final int PHASE_INTERMISSION = 3;

	public static final int MODE_SINGLES = 0;
	public static final int MODE_DOUBLES = 1;
	public static final int MODE_NO_RULES = 2;

	/** 记分牌 NBT 规则架构版本号（< 2 的旧存档若残留旧默认 30 秒，仅首次迁移回 10 秒，之后保留玩家手动修改）。 */
	public static final int CURRENT_RULE_SCHEMA_VERSION = 2;

	private UUID participantA;
	private String nameA = "";
	private boolean aIsMaid;
	private UUID participantA2;
	private String nameA2 = "";
	private boolean a2IsMaid;
	private boolean readyA;

	private UUID participantB;
	private String nameB = "";
	private boolean bIsMaid;
	private UUID participantB2;
	private String nameB2 = "";
	private boolean b2IsMaid;
	private boolean readyB;

	private boolean doublesMode = false;
	private int matchMode = MODE_SINGLES;
	private SportType sportType = SportType.PINGPONG;
	private int targetPoints = 11;
	private final MatchRuleSettings ruleSettings = MatchRuleSettings.fromGlobalDefaults(SportType.PINGPONG);
	private boolean customRuleOverrides = false;
	private int lastPointWinnerIndex = -1;
	private UUID doublesServerUuid;
	private UUID doublesReceiverUuid;
	private UUID doublesExpectedHitterUuid;
	/** 羽毛球双打左右发球区成员快照（偶数分由 right 发/接，奇数分由 left 发/接；仅发球方得分对调，接发方得分不对调）。 */
	private UUID badmintonRightA;
	private UUID badmintonLeftA;
	private UUID badmintonRightB;
	private UUID badmintonLeftB;

	/** 无规则模式动态队伍成员列表与 O(1) 查找索引（支持 50v50+ 百人同台）。 */
	private final List<UUID> noRulesTeamA = new ArrayList<UUID>();
	private final List<UUID> noRulesTeamB = new ArrayList<UUID>();
	private final Set<UUID> noRulesSetA = new HashSet<UUID>();
	private final Set<UUID> noRulesSetB = new HashSet<UUID>();
	private final Map<UUID, Integer> noRulesIndexA = new HashMap<UUID, Integer>();
	private final Map<UUID, Integer> noRulesIndexB = new HashMap<UUID, Integer>();
	private final List<UUID> noRulesPlayersA = new ArrayList<UUID>();
	private final List<UUID> noRulesPlayersB = new ArrayList<UUID>();
	private final List<String> noRulesPreviewA = new ArrayList<String>();
	private final List<String> noRulesPreviewB = new ArrayList<String>();
	private int noRulesCountA;
	private int noRulesCountB;
	private int noRulesServeCursorA;
	private int noRulesServeCursorB;
	/** 当前回合锁定好的无规则模式唯一发球人 UUID（发球完成前不再随查询轮转切换）。 */
	private UUID noRulesLockedServerUuid;

	private int scoreA;
	private int scoreB;
	private int gamesA;
	private int gamesB;
	private int bestOf = 3;
	private int phase = PHASE_WAITING;
	private MatchIntermissionReason intermissionReason = MatchIntermissionReason.NONE;
	private int intermissionTicksRemaining = 0;
	private int lastBroadcastWholeSecond = -1;
	private int gameInitialServer = 0;
	private int matchInitialServer = 0;
	/** A 方当前在本桌长轴上的站位符号（-1 或 +1），局间和决胜局 5 分自动翻转 */
	private int sideSignA = -1;
	private boolean switchedAtFive;

	private UUID winnerUuid;
	private String winnerName = "";
	private String statusNotice = "";
	private UUID lastScoredBallUuid;
	/**
	 * 最近一次判分的来龙去脉（写进 NBT，所以客户端 `/ballsports diag` 也能看到）。
	 *
	 * <p>【为什么要有它】用户报「球落地/出台后分数根本不涨」时，判分链路有三道会**静默请求返回**的闸门
	 * （找不到裁判记分牌 / 发球人不是参赛者 / 比赛不在进行中）。没有这行字就只能猜；
	 * 有了它，一次实测就能看出是被哪一道挡掉的。</p>
	 */
	private String lastJudgeText = "";
	/** 记分赛允许使用的自动模式功能开关由 {@link #ruleSettings} 统一承载 */
	/** 实时多拍数、球速统计（m/s）与必杀制胜分 */
	private int rallyHits;
	private int maxRallyHits;
	private float lastShotSpeedBps;
	private float maxShotSpeedBps;
	private int smashScoresA;
	private int smashScoresB;
	private UUID matchSession;
	private int matchBallSyncCooldown;
	private boolean pendingMigrationDirty = false;

	public ScoreboardBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlocks.SCOREBOARD_BLOCK_ENTITY, pos, state);
		this.bestOf = this.ruleSettings.getDefaultBestOf();
		this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
	}

	@Override
	public void setWorld(World world) {
		super.setWorld(world);
		if (this.pendingMigrationDirty && world != null && !world.isClient) {
			this.pendingMigrationDirty = false;
			this.markDirty();
		}
		ScoreboardMatchRegistry.track(this);
	}

	@Override
	public void markRemoved() {
		if (this.world instanceof ServerWorld) {
			reclaimAllMatchBalls((ServerWorld) this.world, true);
		}
		ScoreboardMatchRegistry.untrack(this);
		super.markRemoved();
	}

	public void onBoardBroken(ServerWorld serverWorld) {
		this.phase = PHASE_WAITING;
		reclaimAllMatchBalls(serverWorld, false);
		this.matchSession = null;
	}

	public UUID getMatchSession() {
		return this.matchSession;
	}

	@Override
	public Text getDisplayName() {
		return Text.translatable(this.isBadmintonMode()
				? "block.ballsports.scoreboard.badminton"
				: "block.ballsports.scoreboard.pingpong");
	}

	@Override
	public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity player) {
		return new ScoreboardScreenHandler(syncId, inv, this.pos);
	}

	@Override
	public Packet<ClientPlayPacketListener> toUpdatePacket() {
		return BlockEntityUpdateS2CPacket.create(this, (be, lookup) -> ((ScoreboardBlockEntity) be).createClientSyncNbt());
	}

	@Override
	public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup registryLookup) {
		return this.createClientSyncNbt();
	}

	/** 供网络下发的精简同步包：无规则百人模式只发送人数、前 4 人摘要与玩家自查名单，避免 NBT 超长。 */
	public NbtCompound createClientSyncNbt() {
		NbtCompound nbt = new NbtCompound();
		writeSharedNbt(nbt, false);
		return nbt;
	}

	@Override
	protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		super.writeNbt(nbt, registryLookup);
		writeSharedNbt(nbt, true);
	}

	private void writeSharedNbt(NbtCompound nbt, boolean fullDiskSave) {
		if (this.participantA != null) {
			nbt.putUuid("ParticipantA", this.participantA);
		}
		nbt.putString("NameA", this.nameA);
		nbt.putBoolean("AIsMaid", this.aIsMaid);
		if (this.participantA2 != null) {
			nbt.putUuid("ParticipantA2", this.participantA2);
		}
		nbt.putString("NameA2", this.nameA2);
		nbt.putBoolean("A2IsMaid", this.a2IsMaid);
		nbt.putBoolean("ReadyA", this.readyA);
		if (this.participantB != null) {
			nbt.putUuid("ParticipantB", this.participantB);
		}
		nbt.putString("NameB", this.nameB);
		nbt.putBoolean("BIsMaid", this.bIsMaid);
		if (this.participantB2 != null) {
			nbt.putUuid("ParticipantB2", this.participantB2);
		}
		nbt.putString("NameB2", this.nameB2);
		nbt.putBoolean("B2IsMaid", this.b2IsMaid);
		nbt.putBoolean("ReadyB", this.readyB);
		nbt.putBoolean("DoublesMode", this.matchMode == MODE_DOUBLES);
		nbt.putInt("MatchMode", this.matchMode);
		nbt.putInt("SportType", this.sportType.id);
		nbt.putInt("TargetPoints", this.targetPoints);
		this.ruleSettings.writeToNbt(nbt);
		nbt.putBoolean("CustomRules", this.customRuleOverrides);
		nbt.putInt("RuleSchemaVersion", CURRENT_RULE_SCHEMA_VERSION);
		nbt.putInt("LastPtWinner", this.lastPointWinnerIndex);
		if (this.doublesServerUuid != null) {
			nbt.putUuid("DoublesSrv", this.doublesServerUuid);
		}
		if (this.doublesReceiverUuid != null) {
			nbt.putUuid("DoublesRcv", this.doublesReceiverUuid);
		}
		if (this.doublesExpectedHitterUuid != null) {
			nbt.putUuid("DoublesExp", this.doublesExpectedHitterUuid);
		}
		if (this.badmintonRightA != null) {
			nbt.putUuid("BadRightA", this.badmintonRightA);
		}
		if (this.badmintonLeftA != null) {
			nbt.putUuid("BadLeftA", this.badmintonLeftA);
		}
		if (this.badmintonRightB != null) {
			nbt.putUuid("BadRightB", this.badmintonRightB);
		}
		if (this.badmintonLeftB != null) {
			nbt.putUuid("BadLeftB", this.badmintonLeftB);
		}
		nbt.putInt("ScoreA", this.scoreA);
		nbt.putInt("ScoreB", this.scoreB);
		nbt.putInt("GamesA", this.gamesA);
		nbt.putInt("GamesB", this.gamesB);
		nbt.putInt("BestOf", this.bestOf);
		nbt.putInt("Phase", this.phase);
		nbt.putInt("IntermissionReason", this.intermissionReason.id);
		nbt.putInt("IntermissionTicks", this.intermissionTicksRemaining);
		nbt.putInt("GameInitSrv", this.gameInitialServer);
		nbt.putInt("MatchInitSrv", this.matchInitialServer);
		nbt.putInt("SideSignA", this.sideSignA);
		nbt.putBoolean("SwitchedAtFive", this.switchedAtFive);
		if (this.winnerUuid != null) {
			nbt.putUuid("WinnerUuid", this.winnerUuid);
		}
		nbt.putString("WinnerName", this.winnerName);
		nbt.putString("StatusNotice", this.statusNotice);
		nbt.putInt("RallyHits", this.rallyHits);
		nbt.putInt("MaxRallyHits", this.maxRallyHits);
		nbt.putFloat("LastShotSpd", this.lastShotSpeedBps);
		nbt.putFloat("MaxShotSpd", this.maxShotSpeedBps);
		nbt.putInt("SmashScoresA", this.smashScoresA);
		nbt.putInt("SmashScoresB", this.smashScoresB);
		if (this.matchSession != null) {
			nbt.putUuid("MatchSession", this.matchSession);
		}
		nbt.putString("LastJudge", this.lastJudgeText);

		int countA = this.world != null && this.world.isClient ? this.noRulesCountA : this.noRulesTeamA.size();
		int countB = this.world != null && this.world.isClient ? this.noRulesCountB : this.noRulesTeamB.size();
		nbt.putInt("NoRulesCountA", countA);
		nbt.putInt("NoRulesCountB", countB);
		nbt.put("NoRulesPreviewA", writeStringList(this.noRulesPreviewA));
		nbt.put("NoRulesPreviewB", writeStringList(this.noRulesPreviewB));
		nbt.put("NoRulesPlayersA", writeUuidList(this.noRulesPlayersA));
		nbt.put("NoRulesPlayersB", writeUuidList(this.noRulesPlayersB));
		if (this.noRulesLockedServerUuid != null) {
			nbt.putUuid("NoRulesLockedSrv", this.noRulesLockedServerUuid);
		}
		if (fullDiskSave) {
			nbt.put("NoRulesTeamA", writeUuidList(this.noRulesTeamA));
			nbt.put("NoRulesTeamB", writeUuidList(this.noRulesTeamB));
		}
	}

	private static NbtList writeUuidList(List<UUID> list) {
		NbtList out = new NbtList();
		for (int i = 0; i < list.size(); i++) {
			out.add(NbtString.of(list.get(i).toString()));
		}
		return out;
	}

	private static NbtList writeStringList(List<String> list) {
		NbtList out = new NbtList();
		int limit = Math.min(list.size(), 4);
		for (int i = 0; i < limit; i++) {
			out.add(NbtString.of(list.get(i)));
		}
		return out;
	}

	@Override
	public void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		super.readNbt(nbt, registryLookup);
		this.participantA = nbt.containsUuid("ParticipantA") ? nbt.getUuid("ParticipantA") : null;
		this.nameA = nbt.getString("NameA");
		this.aIsMaid = nbt.getBoolean("AIsMaid");
		this.participantA2 = nbt.containsUuid("ParticipantA2") ? nbt.getUuid("ParticipantA2") : null;
		this.nameA2 = nbt.getString("NameA2");
		this.a2IsMaid = nbt.getBoolean("A2IsMaid");
		this.readyA = nbt.getBoolean("ReadyA");
		this.participantB = nbt.containsUuid("ParticipantB") ? nbt.getUuid("ParticipantB") : null;
		this.nameB = nbt.getString("NameB");
		this.bIsMaid = nbt.getBoolean("BIsMaid");
		this.participantB2 = nbt.containsUuid("ParticipantB2") ? nbt.getUuid("ParticipantB2") : null;
		this.nameB2 = nbt.getString("NameB2");
		this.b2IsMaid = nbt.getBoolean("B2IsMaid");
		this.readyB = nbt.getBoolean("ReadyB");
		boolean oldDoubles = nbt.getBoolean("DoublesMode");
		this.matchMode = nbt.contains("MatchMode") ? nbt.getInt("MatchMode") : (oldDoubles ? MODE_DOUBLES : MODE_SINGLES);
		if (this.matchMode < MODE_SINGLES || this.matchMode > MODE_NO_RULES) {
			this.matchMode = MODE_SINGLES;
		}
		this.doublesMode = (this.matchMode == MODE_DOUBLES);
		this.sportType = nbt.contains("SportType") ? SportType.byId(nbt.getInt("SportType")) : SportType.PINGPONG;
		int tp = nbt.getInt("TargetPoints");
		this.targetPoints = (tp >= MatchRuleSettings.MIN_TARGET_POINTS && tp <= MatchRuleSettings.MAX_TARGET_POINTS)
				? tp : this.sportType.defaultTargetPoints;
		this.bestOf = Math.max(1, nbt.getInt("BestOf"));
		int ruleSchemaVersion = nbt.contains("RuleSchemaVersion") ? nbt.getInt("RuleSchemaVersion") : 1;
		this.ruleSettings.readFromNbt(nbt, MatchRuleSettings.fromGlobalDefaults(this.sportType));
		if (ruleSchemaVersion < CURRENT_RULE_SCHEMA_VERSION) {
			boolean migratedLegacyTimer = false;
			if (this.ruleSettings.getGameBreakSwitchSeconds() == 30) {
				this.ruleSettings.setGameBreakSwitchSeconds(MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS);
				migratedLegacyTimer = true;
			}
			if (this.ruleSettings.getMidGameSwitchSeconds() == 30) {
				this.ruleSettings.setMidGameSwitchSeconds(MatchRuleSettings.DEFAULT_SIDE_SWITCH_SECONDS);
				migratedLegacyTimer = true;
			}
			if (migratedLegacyTimer) {
				if (this.world != null && !this.world.isClient) {
					this.markDirty();
				} else {
					this.pendingMigrationDirty = true;
				}
			}
		}
		if (!nbt.contains(MatchRuleRegistry.DEFAULT_TARGET_POINTS.nbtKey)) {
			this.ruleSettings.setDefaultTargetPoints(this.targetPoints);
		}
		if (!nbt.contains(MatchRuleRegistry.DEFAULT_BEST_OF.nbtKey) && nbt.contains("BestOf")) {
			this.ruleSettings.setDefaultBestOf(this.bestOf);
		}
		if (this.matchMode != MODE_NO_RULES) {
			this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
		}
		this.bestOf = this.ruleSettings.getDefaultBestOf();
		this.customRuleOverrides = nbt.getBoolean("CustomRules");
		this.lastPointWinnerIndex = nbt.contains("LastPtWinner") ? nbt.getInt("LastPtWinner") : -1;
		this.doublesServerUuid = nbt.containsUuid("DoublesSrv") ? nbt.getUuid("DoublesSrv") : null;
		this.doublesReceiverUuid = nbt.containsUuid("DoublesRcv") ? nbt.getUuid("DoublesRcv") : null;
		this.doublesExpectedHitterUuid = nbt.containsUuid("DoublesExp") ? nbt.getUuid("DoublesExp") : null;
		this.badmintonRightA = nbt.containsUuid("BadRightA") ? nbt.getUuid("BadRightA") : this.participantA;
		this.badmintonLeftA = nbt.containsUuid("BadLeftA") ? nbt.getUuid("BadLeftA") : this.participantA2;
		this.badmintonRightB = nbt.containsUuid("BadRightB") ? nbt.getUuid("BadRightB") : this.participantB;
		this.badmintonLeftB = nbt.containsUuid("BadLeftB") ? nbt.getUuid("BadLeftB") : this.participantB2;
		this.scoreA = nbt.getInt("ScoreA");
		this.scoreB = nbt.getInt("ScoreB");
		this.gamesA = nbt.getInt("GamesA");
		this.gamesB = nbt.getInt("GamesB");
		this.phase = nbt.getInt("Phase");
		this.intermissionReason = MatchIntermissionReason.byId(nbt.getInt("IntermissionReason"));
		this.intermissionTicksRemaining = Math.max(0, nbt.getInt("IntermissionTicks"));
		if (this.phase != PHASE_INTERMISSION) {
			this.intermissionReason = MatchIntermissionReason.NONE;
			this.intermissionTicksRemaining = 0;
		}
		this.gameInitialServer = nbt.getInt("GameInitSrv");
		this.matchInitialServer = nbt.getInt("MatchInitSrv");
		int s = nbt.getInt("SideSignA");
		this.sideSignA = s == 0 ? -1 : s;
		this.switchedAtFive = nbt.getBoolean("SwitchedAtFive");
		this.winnerUuid = nbt.containsUuid("WinnerUuid") ? nbt.getUuid("WinnerUuid") : null;
		this.winnerName = nbt.getString("WinnerName");
		this.statusNotice = nbt.getString("StatusNotice");
		this.rallyHits = nbt.getInt("RallyHits");
		this.maxRallyHits = nbt.getInt("MaxRallyHits");
		this.lastShotSpeedBps = nbt.getFloat("LastShotSpd");
		this.maxShotSpeedBps = nbt.getFloat("MaxShotSpd");
		this.smashScoresA = nbt.getInt("SmashScoresA");
		this.smashScoresB = nbt.getInt("SmashScoresB");
		this.matchSession = nbt.containsUuid("MatchSession") ? nbt.getUuid("MatchSession") : null;
		this.lastJudgeText = nbt.getString("LastJudge");

		this.noRulesCountA = Math.max(0, nbt.getInt("NoRulesCountA"));
		this.noRulesCountB = Math.max(0, nbt.getInt("NoRulesCountB"));
		readStringList(nbt, "NoRulesPreviewA", this.noRulesPreviewA);
		readStringList(nbt, "NoRulesPreviewB", this.noRulesPreviewB);
		readUuidList(nbt, "NoRulesPlayersA", this.noRulesPlayersA);
		readUuidList(nbt, "NoRulesPlayersB", this.noRulesPlayersB);
		this.noRulesLockedServerUuid = nbt.containsUuid("NoRulesLockedSrv") ? nbt.getUuid("NoRulesLockedSrv") : null;
		if (nbt.contains("NoRulesTeamA")) {
			readUuidList(nbt, "NoRulesTeamA", this.noRulesTeamA);
			readUuidList(nbt, "NoRulesTeamB", this.noRulesTeamB);
			rebuildNoRulesIndices();
		} else {
			// 客户端更新包：用下发的玩家名单维持本机 Join/Leave 按钮状态
			this.noRulesTeamA.clear();
			this.noRulesTeamA.addAll(this.noRulesPlayersA);
			this.noRulesTeamB.clear();
			this.noRulesTeamB.addAll(this.noRulesPlayersB);
			rebuildNoRulesIndices();
		}
		ScoreboardMatchRegistry.track(this);
	}

	private static void readUuidList(NbtCompound nbt, String key, List<UUID> out) {
		out.clear();
		if (!nbt.contains(key, NbtElement.LIST_TYPE)) {
			return;
		}
		NbtList list = nbt.getList(key, NbtElement.STRING_TYPE);
		for (int i = 0; i < list.size(); i++) {
			try {
				out.add(UUID.fromString(list.getString(i)));
			} catch (IllegalArgumentException ignored) {
			}
		}
	}

	private static void readStringList(NbtCompound nbt, String key, List<String> out) {
		out.clear();
		if (!nbt.contains(key, NbtElement.LIST_TYPE)) {
			return;
		}
		NbtList list = nbt.getList(key, NbtElement.STRING_TYPE);
		for (int i = 0; i < list.size(); i++) {
			out.add(list.getString(i));
		}
	}

	private void rebuildNoRulesIndices() {
		this.noRulesSetA.clear();
		this.noRulesIndexA.clear();
		for (int i = 0; i < this.noRulesTeamA.size(); i++) {
			UUID uid = this.noRulesTeamA.get(i);
			this.noRulesSetA.add(uid);
			this.noRulesIndexA.put(uid, i);
		}
		this.noRulesSetB.clear();
		this.noRulesIndexB.clear();
		for (int i = 0; i < this.noRulesTeamB.size(); i++) {
			UUID uid = this.noRulesTeamB.get(i);
			this.noRulesSetB.add(uid);
			this.noRulesIndexB.put(uid, i);
		}
		if (this.world == null || !this.world.isClient) {
			this.noRulesCountA = this.noRulesTeamA.size();
			this.noRulesCountB = this.noRulesTeamB.size();
		}
	}

	public UUID getParticipantA() {
		return this.participantA;
	}

	public String getNameA() {
		return this.nameA;
	}

	public boolean isAIsMaid() {
		return this.aIsMaid;
	}

	public boolean isReadyA() {
		return this.readyA;
	}

	public UUID getParticipantB() {
		return this.participantB;
	}

	public String getNameB() {
		return this.nameB;
	}

	public boolean isBIsMaid() {
		return this.bIsMaid;
	}

	public boolean isReadyB() {
		return this.readyB;
	}

	public UUID getParticipantA2() {
		return this.participantA2;
	}

	public String getNameA2() {
		return this.nameA2;
	}

	public boolean isA2IsMaid() {
		return this.a2IsMaid;
	}

	public UUID getParticipantB2() {
		return this.participantB2;
	}

	public String getNameB2() {
		return this.nameB2;
	}

	public boolean isB2IsMaid() {
		return this.b2IsMaid;
	}

	public boolean isDoublesMode() {
		return this.matchMode == MODE_DOUBLES;
	}

	public boolean isNoRulesMode() {
		return this.matchMode == MODE_NO_RULES;
	}

	/**
	 * 单一权威的羽毛球单打/双打边线宽度判定：
	 * - 1v1 单打（{@code MODE_SINGLES} 或无规则大乱斗双方各 <= 1 人）：使用单打内侧边线（5.5）；
	 * - 双打或每边 >= 2 人大乱斗（如 spawn 2 / spawn10v10）：使用双打外侧边线（6.5）。
	 */
	public boolean isEffectiveBadmintonDoubles() {
		if (this.matchMode == MODE_DOUBLES) {
			return true;
		}
		if (this.matchMode == MODE_NO_RULES) {
			return this.noRulesTeamA.size() >= 2 || this.noRulesTeamB.size() >= 2;
		}
		return false;
	}

	public boolean isSinglesBadminton() {
		return !isEffectiveBadmintonDoubles();
	}

	public int getMatchMode() {
		return this.matchMode;
	}

	public SportType getSportType() {
		return this.sportType;
	}

	public boolean isBadmintonMode() {
		return this.sportType != null && this.sportType.isBadminton();
	}

	public boolean isStaminaEnabled() {
		return this.ruleSettings.isStaminaEnabled();
	}

	public boolean isRefillStaminaBetweenGames() {
		return this.ruleSettings.isRefillStaminaBetweenGames();
	}

	public MatchRuleSettings getRuleSettings() {
		return this.ruleSettings;
	}

	public int getGameBreakSwitchSeconds() {
		return this.ruleSettings.getGameBreakSwitchSeconds();
	}

	public int getMidGameSwitchSeconds() {
		return this.ruleSettings.getMidGameSwitchSeconds();
	}

	public int getMatchStartPrepSeconds() {
		return this.ruleSettings.getMatchStartPrepSeconds();
	}

	public int getStaminaDrainPercent() {
		return this.ruleSettings.getStaminaDrainPercent();
	}

	public boolean isIntermission() {
		return this.phase == PHASE_INTERMISSION;
	}

	public boolean isMatchActiveOrIntermission() {
		return this.phase == PHASE_PLAYING || this.phase == PHASE_INTERMISSION;
	}

	public MatchIntermissionReason getIntermissionReason() {
		return this.intermissionReason != null ? this.intermissionReason : MatchIntermissionReason.NONE;
	}

	public int getIntermissionTicksRemaining() {
		return Math.max(0, this.intermissionTicksRemaining);
	}

	public int getIntermissionSecondsRemaining() {
		if (this.phase != PHASE_INTERMISSION || this.intermissionTicksRemaining <= 0) {
			return 0;
		}
		return (this.intermissionTicksRemaining + 19) / 20;
	}

	public void configureForBadminton() {
		if (isMatchActiveOrIntermission() || this.phase == PHASE_MATCH_OVER) {
			resetMatch();
		} else if (this.world instanceof ServerWorld) {
			reclaimAllMatchBalls((ServerWorld) this.world, false);
		}
		this.sportType = SportType.BADMINTON;
		this.matchMode = MODE_SINGLES;
		this.doublesMode = false;
		this.ruleSettings.copyFrom(BallSportsMatchConfig.defaultsCopy(SportType.BADMINTON));
		this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
		this.bestOf = this.ruleSettings.getDefaultBestOf();
		this.customRuleOverrides = false;
		sync();
	}

	public void configureForPingPong() {
		if (isMatchActiveOrIntermission() || this.phase == PHASE_MATCH_OVER) {
			resetMatch();
		} else if (this.world instanceof ServerWorld) {
			reclaimAllMatchBalls((ServerWorld) this.world, false);
		}
		this.sportType = SportType.PINGPONG;
		this.ruleSettings.copyFrom(BallSportsMatchConfig.defaultsCopy(SportType.PINGPONG));
		this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
		this.bestOf = this.ruleSettings.getDefaultBestOf();
		this.customRuleOverrides = false;
		sync();
	}

	/** 当全局默认配置更新且当前记分牌尚未手动覆盖规则时，在等待状态下同步最新默认规则。 */
	public void applyGlobalDefaultsIfNotCustomized(SportType updatedSport) {
		if (updatedSport == null || this.sportType != updatedSport
				|| this.phase != PHASE_WAITING || this.customRuleOverrides) {
			return;
		}
		this.ruleSettings.copyFrom(BallSportsMatchConfig.defaultsCopy(updatedSport));
		if (this.matchMode != MODE_NO_RULES) {
			this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
		}
		this.bestOf = this.ruleSettings.getDefaultBestOf();
		sync();
	}

	public int getTargetPoints() {
		if (this.matchMode == MODE_NO_RULES) {
			return this.targetPoints;
		}
		return this.ruleSettings.getDefaultTargetPoints();
	}

	public int getTeamACount() {
		if (this.matchMode != MODE_NO_RULES) {
			int c = this.participantA != null ? 1 : 0;
			if (this.isDoublesMode() && this.participantA2 != null) {
				c++;
			}
			return c;
		}
		return (this.world != null && this.world.isClient) ? this.noRulesCountA : this.noRulesTeamA.size();
	}

	public int getTeamBCount() {
		if (this.matchMode != MODE_NO_RULES) {
			int c = this.participantB != null ? 1 : 0;
			if (this.isDoublesMode() && this.participantB2 != null) {
				c++;
			}
			return c;
		}
		return (this.world != null && this.world.isClient) ? this.noRulesCountB : this.noRulesTeamB.size();
	}

	/** 供 100 名女仆 O(1) 查询自己在本队阵型中的 [slotIndex, teamSize]，不在名单返回 null。 */
	public int[] getNoRulesSlotInfo(UUID uuid) {
		if (this.matchMode != MODE_NO_RULES || uuid == null) {
			return null;
		}
		Integer idxA = this.noRulesIndexA.get(uuid);
		if (idxA != null) {
			return new int[]{idxA.intValue(), this.noRulesTeamA.size()};
		}
		Integer idxB = this.noRulesIndexB.get(uuid);
		if (idxB != null) {
			return new int[]{idxB.intValue(), this.noRulesTeamB.size()};
		}
		return null;
	}

	public List<UUID> getNoRulesTeamCopy(int sideSign) {
		if (this.matchMode != MODE_NO_RULES || sideSign == 0) {
			return java.util.Collections.emptyList();
		}
		List<UUID> src = (sideSign == this.sideSignA) ? this.noRulesTeamA : this.noRulesTeamB;
		return new ArrayList<UUID>(src);
	}

	public UUID getDoublesServerUuid() {
		return this.doublesServerUuid;
	}

	public UUID getDoublesReceiverUuid() {
		return this.doublesReceiverUuid;
	}

	public UUID getDoublesExpectedHitterUuid() {
		return this.doublesExpectedHitterUuid;
	}

	/** 羽毛球单/双打通用：判断当前发球方分数奇偶以确定右区（true，偶数分）或左区（false，奇数分）。 */
	public boolean isCurrentBadmintonServeRightCourt() {
		int srvSide = getCurrentServerIndex();
		int srvScore = srvSide == 0 ? this.scoreA : this.scoreB;
		return (srvScore & 1) == 0;
	}

	/**
	 * 返回羽毛球双打选手当前所在的发球站位区：+1 = 右发球区，-1 = 左发球区，0 = 非双打或未就绪。
	 */
	public int getBadmintonDoublesBoxSign(UUID uuid) {
		if (!this.doublesMode || uuid == null) {
			return 0;
		}
		if (uuid.equals(this.badmintonRightA) || uuid.equals(this.badmintonRightB)) {
			return 1;
		}
		if (uuid.equals(this.badmintonLeftA) || uuid.equals(this.badmintonLeftB)) {
			return -1;
		}
		return isSlotOne(uuid) ? 1 : -1;
	}

	private void initBadmintonDoublesCourts() {
		this.badmintonRightA = this.participantA;
		this.badmintonLeftA = this.participantA2;
		this.badmintonRightB = this.participantB;
		this.badmintonLeftB = this.participantB2;
	}

	private void resolveDoublesServeAndReceiveForBadminton(int servingSideIdx) {
		if (this.badmintonRightA == null) {
			this.badmintonRightA = this.participantA;
		}
		if (this.badmintonLeftA == null) {
			this.badmintonLeftA = this.participantA2;
		}
		if (this.badmintonRightB == null) {
			this.badmintonRightB = this.participantB;
		}
		if (this.badmintonLeftB == null) {
			this.badmintonLeftB = this.participantB2;
		}
		int srvScore = servingSideIdx == 0 ? this.scoreA : this.scoreB;
		boolean even = (srvScore & 1) == 0;
		this.doublesServerUuid = servingSideIdx == 0
				? (even ? this.badmintonRightA : this.badmintonLeftA)
				: (even ? this.badmintonRightB : this.badmintonLeftB);
		this.doublesReceiverUuid = servingSideIdx == 0
				? (even ? this.badmintonRightB : this.badmintonLeftB)
				: (even ? this.badmintonRightA : this.badmintonLeftA);
		this.doublesExpectedHitterUuid = this.doublesServerUuid;
	}

	public String getDoublesReceiverName() {
		return nameOf(this.doublesReceiverUuid);
	}

	public String getDoublesExpectedHitterName() {
		return nameOf(this.doublesExpectedHitterUuid);
	}

	public String getTeamLabelA() {
		if (this.isNoRulesMode()) {
			int count = this.getTeamACount();
			if (count == 0) {
				return "";
			}
			if (count == 1 && !this.noRulesPreviewA.isEmpty()) {
				return this.noRulesPreviewA.get(0);
			}
			return Text.translatable("gui.ballsports.scoreboard.team_a_count", count).getString();
		}
		if (!this.isDoublesMode()) {
			return this.nameA;
		}
		if (this.nameA.isEmpty() && this.nameA2.isEmpty()) {
			return "";
		}
		return (this.nameA.isEmpty() ? "?" : this.nameA) + " & " + (this.nameA2.isEmpty() ? "?" : this.nameA2);
	}

	public String getTeamLabelB() {
		if (this.isNoRulesMode()) {
			int count = this.getTeamBCount();
			if (count == 0) {
				return "";
			}
			if (count == 1 && !this.noRulesPreviewB.isEmpty()) {
				return this.noRulesPreviewB.get(0);
			}
			return Text.translatable("gui.ballsports.scoreboard.team_b_count", count).getString();
		}
		if (!this.isDoublesMode()) {
			return this.nameB;
		}
		if (this.nameB.isEmpty() && this.nameB2.isEmpty()) {
			return "";
		}
		return (this.nameB.isEmpty() ? "?" : this.nameB) + " & " + (this.nameB2.isEmpty() ? "?" : this.nameB2);
	}

	public UUID getPartnerUuid(UUID uuid) {
		if (!this.doublesMode || uuid == null) {
			return null;
		}
		if (uuid.equals(this.participantA)) {
			return this.participantA2;
		}
		if (uuid.equals(this.participantA2)) {
			return this.participantA;
		}
		if (uuid.equals(this.participantB)) {
			return this.participantB2;
		}
		if (uuid.equals(this.participantB2)) {
			return this.participantB;
		}
		return null;
	}

	public boolean isSlotOne(UUID uuid) {
		return uuid != null && (uuid.equals(this.participantA) || uuid.equals(this.participantB));
	}

	private String nameOf(UUID uuid) {
		if (uuid == null) {
			return "";
		}
		if (uuid.equals(this.participantA)) {
			return this.nameA;
		}
		if (uuid.equals(this.participantA2)) {
			return this.nameA2;
		}
		if (uuid.equals(this.participantB)) {
			return this.nameB;
		}
		if (uuid.equals(this.participantB2)) {
			return this.nameB2;
		}
		return "";
	}

	public int getScoreA() {
		return this.scoreA;
	}

	public int getScoreB() {
		return this.scoreB;
	}

	public int getGamesA() {
		return this.gamesA;
	}

	public int getGamesB() {
		return this.gamesB;
	}

	public int getBestOf() {
		return this.bestOf;
	}

	public int getPhase() {
		return this.phase;
	}

	public int getSideSignA() {
		return this.sideSignA;
	}

	public String getWinnerName() {
		return this.winnerName;
	}

	public String getStatusNotice() {
		return this.statusNotice;
	}

	/** 最近一次判分的来龙去脉（供 `/ballsports diag` 与日志排查）。 */
	public String getLastJudgeText() {
		return this.lastJudgeText;
	}

	/** 记一次判分痕迹：写进字段（随 NBT 同步到客户端）+ 打日志。 */
	public void noteJudge(String text) {
		this.lastJudgeText = text;
		com.whale.ballsports.BallSportsMod.LOGGER.info("[judge] {}", text);
	}

	public boolean isAllowAutoHand() {
		return this.ruleSettings.isAllowAutoHand();
	}

	public boolean isAllowAutoTilt() {
		return this.ruleSettings.isAllowAutoTilt();
	}

	public boolean isAllowAutoSide() {
		return this.ruleSettings.isAllowAutoSide();
	}

	public boolean isAllowAutoPower() {
		return this.ruleSettings.isAllowAutoPower();
	}

	public int getRallyHits() {
		return this.rallyHits;
	}

	public int getMaxRallyHits() {
		return this.maxRallyHits;
	}

	public float getLastShotSpeedBps() {
		return this.lastShotSpeedBps;
	}

	public float getMaxShotSpeedBps() {
		return this.maxShotSpeedBps;
	}

	public int getSmashScoresA() {
		return this.smashScoresA;
	}

	public int getSmashScoresB() {
		return this.smashScoresB;
	}

	public boolean isDeuce() {
		int cap = this.isBadmintonMode() ? 20 : 10;
		return this.phase == PHASE_PLAYING && this.scoreA >= cap && this.scoreB >= cap;
	}

	/** 返回当前发球方队伍索引（0=A 红方，1=B 蓝方）。乒乓球 10 平前每 2 分轮换；羽毛球每球得分者发球。 */
	public int getCurrentServerIndex() {
		if (this.doublesMode && this.doublesServerUuid != null) {
			return (this.doublesServerUuid.equals(this.participantA) || this.doublesServerUuid.equals(this.participantA2)) ? 0 : 1;
		}
		if (this.isBadmintonMode()) {
			return this.lastPointWinnerIndex >= 0 ? this.lastPointWinnerIndex : (this.gameInitialServer & 1);
		}
		int total = this.scoreA + this.scoreB;
		if (this.scoreA >= 10 && this.scoreB >= 10) {
			return (this.gameInitialServer + (total - 20)) & 1;
		}
		return (this.gameInitialServer + (total / 2)) & 1;
	}

	/** 当前发球权还剩几球（羽毛球固定 1，乒乓球常规 2 或 1、10 平后固定 1）。 */
	public int getRemainingServes() {
		if (this.isBadmintonMode()) {
			return 1;
		}
		if (this.scoreA >= 10 && this.scoreB >= 10) {
			return 1;
		}
		return 2 - ((this.scoreA + this.scoreB) & 1);
	}

	public UUID getCurrentServerUuid() {
		if (this.isNoRulesMode()) {
			if (this.noRulesLockedServerUuid != null) {
				if (this.world instanceof ServerWorld) {
					LivingEntity locked = resolveLiving((ServerWorld) this.world, this.noRulesLockedServerUuid);
					if (locked != null && locked.isAlive()) {
						return this.noRulesLockedServerUuid;
					}
					lockNoRulesServer((ServerWorld) this.world, false);
					return this.noRulesLockedServerUuid;
				}
				return this.noRulesLockedServerUuid;
			}
			List<UUID> players = getCurrentServerIndex() == 0 ? this.noRulesPlayersA : this.noRulesPlayersB;
			if (!players.isEmpty()) {
				return players.get(0);
			}
			List<UUID> team = getCurrentServerIndex() == 0 ? this.noRulesTeamA : this.noRulesTeamB;
			if (team.isEmpty()) {
				return null;
			}
			int cursor = getCurrentServerIndex() == 0 ? this.noRulesServeCursorA : this.noRulesServeCursorB;
			return team.get(Math.floorMod(cursor, team.size()));
		}
		if (this.isDoublesMode() && this.doublesServerUuid != null) {
			return this.doublesServerUuid;
		}
		return getCurrentServerIndex() == 0 ? this.participantA : this.participantB;
	}

	public LivingEntity resolveCurrentServerEntity(ServerWorld world) {
		if (world == null) {
			return null;
		}
		if (!this.isNoRulesMode()) {
			UUID uid = getCurrentServerUuid();
			return resolveLiving(world, uid);
		}
		if (this.noRulesLockedServerUuid != null) {
			LivingEntity locked = resolveLiving(world, this.noRulesLockedServerUuid);
			if (locked != null && locked.isAlive()) {
				return locked;
			}
		}
		return lockNoRulesServer(world, false);
	}

	/**
	 * 一次性选定并锁定无规则模式下当前发球方的唯一发球实体，
	 * 避免每次轮询或还球 tick 递增游标导致发球权和乒乓球在多个女仆间乱飞。
	 */
	private LivingEntity lockNoRulesServer(ServerWorld world, boolean advanceCursor) {
		boolean srvA = getCurrentServerIndex() == 0;
		List<UUID> players = srvA ? this.noRulesPlayersA : this.noRulesPlayersB;
		if (world != null) {
			for (int i = 0; i < players.size(); i++) {
				LivingEntity e = resolveLiving(world, players.get(i));
				if (e != null && e.isAlive()) {
					this.noRulesLockedServerUuid = e.getUuid();
					return e;
				}
			}
		} else if (!players.isEmpty()) {
			this.noRulesLockedServerUuid = players.get(0);
			return null;
		}
		List<UUID> team = srvA ? this.noRulesTeamA : this.noRulesTeamB;
		if (team.isEmpty()) {
			this.noRulesLockedServerUuid = null;
			return null;
		}
		int start = srvA ? this.noRulesServeCursorA : this.noRulesServeCursorB;
		if (world == null) {
			int idx = Math.floorMod(start, team.size());
			this.noRulesLockedServerUuid = team.get(idx);
			if (advanceCursor) {
				if (srvA) {
					this.noRulesServeCursorA = (idx + 1) % team.size();
				} else {
					this.noRulesServeCursorB = (idx + 1) % team.size();
				}
			}
			return null;
		}
		for (int step = 0; step < team.size(); step++) {
			int idx = Math.floorMod(start + step, team.size());
			LivingEntity e = resolveLiving(world, team.get(idx));
			if (e != null && e.isAlive()) {
				this.noRulesLockedServerUuid = e.getUuid();
				if (advanceCursor) {
					if (srvA) {
						this.noRulesServeCursorA = (idx + 1) % team.size();
					} else {
						this.noRulesServeCursorB = (idx + 1) % team.size();
					}
				}
				return e;
			}
		}
		this.noRulesLockedServerUuid = null;
		return null;
	}

	public String getCurrentServerName() {
		if (this.isNoRulesMode()) {
			return getCurrentServerIndex() == 0 ? getTeamLabelA() : getTeamLabelB();
		}
		if (this.isDoublesMode() && this.doublesServerUuid != null) {
			return nameOf(this.doublesServerUuid);
		}
		return getCurrentServerIndex() == 0 ? this.nameA : this.nameB;
	}

	public boolean isParticipant(UUID uuid) {
		if (uuid == null) {
			return false;
		}
		if (this.isNoRulesMode()) {
			return this.noRulesSetA.contains(uuid) || this.noRulesSetB.contains(uuid);
		}
		if (uuid.equals(this.participantA) || uuid.equals(this.participantB)) {
			return true;
		}
		return this.isDoublesMode() && (uuid.equals(this.participantA2) || uuid.equals(this.participantB2));
	}

	/** 若实体参与比赛且比赛处于进行中或换边间歇，返回其当前半区符号（-1 或 +1），否则返回 0。 */
	public int assignedSideSign(UUID uuid) {
		if (!isMatchActiveOrIntermission() || uuid == null) {
			return 0;
		}
		if (this.isNoRulesMode()) {
			if (this.noRulesSetA.contains(uuid)) {
				return this.sideSignA;
			}
			if (this.noRulesSetB.contains(uuid)) {
				return -this.sideSignA;
			}
			return 0;
		}
		if (uuid.equals(this.participantA) || (this.isDoublesMode() && uuid.equals(this.participantA2))) {
			return this.sideSignA;
		}
		if (uuid.equals(this.participantB) || (this.isDoublesMode() && uuid.equals(this.participantB2))) {
			return -this.sideSignA;
		}
		return 0;
	}

	public int sideSignOfServer() {
		return getCurrentServerIndex() == 0 ? this.sideSignA : -this.sideSignA;
	}

	public void handleGuiAction(ServerPlayerEntity actor, int action) {
		if (!(this.world instanceof ServerWorld)) {
			return;
		}
		ServerWorld serverWorld = (ServerWorld) this.world;
		switch (action) {
			case 0: // 准备/取消 A
				toggleReadySide(actor, true);
				break;
			case 1: // 准备/取消 B
				toggleReadySide(actor, false);
				break;
			case 2: // 玩家加入/退出 红1
				toggleJoinSide(actor, true, true);
				break;
			case 3: // 玩家加入/退出 蓝1
				toggleJoinSide(actor, false, true);
				break;
			case 4: // 绑定附近女仆到 红1
				bindNearbyMaid(serverWorld, actor, true, true);
				break;
			case 5: // 绑定附近女仆到 蓝1
				bindNearbyMaid(serverWorld, actor, false, true);
				break;
			case 6: // 切换赛制（1/3/5 局）
				if (this.phase == PHASE_MATCH_OVER) {
					resetMatch();
				}
				if (this.phase == PHASE_WAITING) {
					this.bestOf = this.bestOf == 1 ? 3 : (this.bestOf == 3 ? 5 : 1);
					this.ruleSettings.setDefaultBestOf(this.bestOf);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 7: // 重置比赛
				resetMatch();
				break;
			case 8: // 允许/禁用自动切手
				if (!isMatchActiveOrIntermission()) {
					this.ruleSettings.stepOption(MatchRuleRegistry.ALLOW_AUTO_HAND.id, 1);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 9: // 允许/禁用自动倾角
				if (!isMatchActiveOrIntermission()) {
					this.ruleSettings.stepOption(MatchRuleRegistry.ALLOW_AUTO_TILT.id, 1);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 10: // 允许/禁用自动 A/D 变线
				if (!isMatchActiveOrIntermission()) {
					this.ruleSettings.stepOption(MatchRuleRegistry.ALLOW_AUTO_SIDE.id, 1);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 11: // 允许/禁用自动调力度
				if (!isMatchActiveOrIntermission()) {
					this.ruleSettings.stepOption(MatchRuleRegistry.ALLOW_AUTO_POWER.id, 1);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 12: // 切换 单打 -> 双打 -> 无规则 模式
				if (this.phase == PHASE_MATCH_OVER) {
					resetMatch();
				}
				if (this.phase == PHASE_WAITING) {
					this.matchMode = (this.matchMode + 1) % 3;
					this.doublesMode = (this.matchMode == MODE_DOUBLES);
					if (this.matchMode != MODE_DOUBLES) {
						this.participantA2 = null;
						this.nameA2 = "";
						this.a2IsMaid = false;
						this.participantB2 = null;
						this.nameB2 = "";
						this.b2IsMaid = false;
						this.doublesServerUuid = null;
						this.doublesReceiverUuid = null;
						this.doublesExpectedHitterUuid = null;
						this.badmintonRightA = null;
						this.badmintonLeftA = null;
						this.badmintonRightB = null;
						this.badmintonLeftB = null;
					}
					this.readyA = false;
					this.readyB = false;
					sync();
				}
				break;
			case 13: // 玩家加入/退出 红2
				toggleJoinSide(actor, true, false);
				break;
			case 14: // 玩家加入/退出 蓝2
				toggleJoinSide(actor, false, false);
				break;
			case 15: // 绑定附近女仆到 红2
				bindNearbyMaid(serverWorld, actor, true, false);
				break;
			case 16: // 绑定附近女仆到 蓝2
				bindNearbyMaid(serverWorld, actor, false, false);
				break;
			case 17: // 无规则模式切换目标分 11 -> 21 -> 50
				if (this.phase == PHASE_MATCH_OVER) {
					resetMatch();
				}
				if (this.phase == PHASE_WAITING && this.matchMode == MODE_NO_RULES) {
					this.targetPoints = this.targetPoints == 11 ? 21 : (this.targetPoints == 21 ? 50 : 11);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 18: // 无规则：按半场一键绑定红队
				batchBindHalfCourt(serverWorld, actor, true);
				break;
			case 19: // 无规则：按半场一键绑定蓝队
				batchBindHalfCourt(serverWorld, actor, false);
				break;
			case 20: // 无规则：清空双方动态名单
				if (!isMatchActiveOrIntermission() && this.matchMode == MODE_NO_RULES) {
					clearNoRulesRosters();
					sync();
				}
				break;
			case 21: // 规则开关：启用/关闭比赛体力机制
				if (!isMatchActiveOrIntermission()) {
					this.ruleSettings.stepOption(MatchRuleRegistry.STAMINA_ENABLED.id, 1);
					this.customRuleOverrides = true;
					sync();
				}
				break;
			case 22: // 切换项目：乒乓球 <-> 羽毛球
				if (this.phase == PHASE_MATCH_OVER) {
					resetMatch();
				}
				if (this.phase == PHASE_WAITING) {
					if (this.isBadmintonMode()) {
						configureForPingPong();
					} else {
						configureForBadminton();
					}
				}
				break;
			case 23: // 跳过当前换边间歇倒计时，立即继续比赛
				skipIntermission(serverWorld);
				break;
			default:
				break;
		}
	}

	/**
	 * 通用声明式比赛规则项设置入口（由记分牌面板步进、指令或配置同步统一调用，单场实时生效）。
	 */
	public boolean applyRuleOptionInt(String ruleId, int rawValue) {
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return false;
		}
		if (opt.kind == MatchRuleOption.ValueKind.BOOLEAN && isMatchActiveOrIntermission()) {
			return false;
		}
		int prevInt = opt.getInt(this.ruleSettings);
		if (!this.ruleSettings.applyOptionInt(ruleId, rawValue)) {
			return false;
		}
		this.customRuleOverrides = true;
		syncDerivedRuleFields(opt);
		onRuleOptionChangedLive(opt, prevInt);
		sync();
		return true;
	}

	public boolean stepRuleOption(String ruleId, int direction) {
		MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return false;
		}
		if (opt.kind == MatchRuleOption.ValueKind.BOOLEAN && isMatchActiveOrIntermission()) {
			return false;
		}
		int prevInt = opt.getInt(this.ruleSettings);
		this.ruleSettings.stepOption(ruleId, direction);
		this.customRuleOverrides = true;
		syncDerivedRuleFields(opt);
		onRuleOptionChangedLive(opt, prevInt);
		sync();
		return true;
	}

	private void syncDerivedRuleFields(MatchRuleOption opt) {
		if (opt == MatchRuleRegistry.DEFAULT_BEST_OF) {
			this.bestOf = this.ruleSettings.getDefaultBestOf();
		} else if (opt == MatchRuleRegistry.DEFAULT_TARGET_POINTS && this.matchMode != MODE_NO_RULES) {
			this.targetPoints = this.ruleSettings.getDefaultTargetPoints();
		}
	}

	private void onRuleOptionChangedLive(MatchRuleOption opt, int prevSec) {
		if (this.phase != PHASE_INTERMISSION || !(this.world instanceof ServerWorld)) {
			return;
		}
		boolean matchesActive = (this.intermissionReason == MatchIntermissionReason.BETWEEN_GAMES_SIDE_SWITCH
				&& opt == MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS)
				|| (this.intermissionReason == MatchIntermissionReason.MID_GAME_SIDE_SWITCH
				&& opt == MatchRuleRegistry.MID_GAME_SWITCH_SECONDS)
				|| (this.intermissionReason == MatchIntermissionReason.MATCH_START_PREP
				&& opt == MatchRuleRegistry.MATCH_START_PREP_SECONDS);
		if (!matchesActive) {
			return;
		}
		int newSec = opt.getInt(this.ruleSettings);
		if (newSec <= 0) {
			finishIntermission((ServerWorld) this.world);
		} else {
			int deltaTicks = (newSec - prevSec) * 20;
			int updated = Math.max(1, Math.min(newSec * 20, this.intermissionTicksRemaining + deltaTicks));
			this.intermissionTicksRemaining = updated;
			this.lastBroadcastWholeSecond = (updated + 19) / 20;
		}
	}

	public void tickIntermissionServer(ServerWorld serverWorld) {
		if (this.phase != PHASE_INTERMISSION || serverWorld == null) {
			return;
		}
		this.intermissionTicksRemaining--;
		if (this.intermissionTicksRemaining <= 0) {
			finishIntermission(serverWorld);
			return;
		}
		int wholeSec = (this.intermissionTicksRemaining + 19) / 20;
		if (wholeSec != this.lastBroadcastWholeSecond) {
			this.lastBroadcastWholeSecond = wholeSec;
			if (wholeSec >= 1 && wholeSec <= 3) {
				playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 1.15F + 0.14F * (4 - wholeSec));
			}
			sync();
		}
	}

	public void skipIntermission(ServerWorld serverWorld) {
		if (this.phase == PHASE_INTERMISSION && serverWorld != null) {
			finishIntermission(serverWorld);
		}
	}

	private void enterIntermission(ServerWorld serverWorld, MatchIntermissionReason reason, int seconds) {
		clearVenueLiveProjectiles(serverWorld);
		if (seconds <= 0) {
			return;
		}
		this.phase = PHASE_INTERMISSION;
		this.intermissionReason = reason;
		this.intermissionTicksRemaining = seconds * 20;
		this.lastBroadcastWholeSecond = seconds;
		this.statusNotice = "message.ballsports.scoreboard.intermission_started";
		String msgKey;
		if (reason == MatchIntermissionReason.BETWEEN_GAMES_SIDE_SWITCH) {
			msgKey = "message.ballsports.scoreboard.intermission_game_break";
		} else if (reason == MatchIntermissionReason.MID_GAME_SIDE_SWITCH) {
			msgKey = "message.ballsports.scoreboard.intermission_mid_game";
		} else {
			msgKey = "message.ballsports.scoreboard.intermission_start_prep";
		}
		broadcastNearby(Text.translatable(msgKey, seconds).formatted(Formatting.AQUA));
		playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), 1.05F);
	}

	private void finishIntermission(ServerWorld serverWorld) {
		clearVenueLiveProjectiles(serverWorld);
		this.phase = PHASE_PLAYING;
		this.intermissionReason = MatchIntermissionReason.NONE;
		this.intermissionTicksRemaining = 0;
		this.lastBroadcastWholeSecond = -1;
		this.statusNotice = "message.ballsports.scoreboard.intermission_resumed";
		broadcastNearby(Text.translatable("message.ballsports.scoreboard.intermission_resumed").formatted(Formatting.GREEN));
		playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 1.25F);
		syncMatchBallOwnership(serverWorld);
		sync();
	}

	private void clearVenueLiveProjectiles(ServerWorld serverWorld) {
		VenueBounds venue = findVenueBounds(serverWorld);
		Vec3d center = venue != null ? venue.center : Vec3d.ofCenter(this.pos);
		double rx = venue != null ? venue.halfAlong + 28.0 : 28.0;
		double rz = venue != null ? venue.halfAcross + 24.0 : 24.0;
		Box clearBox = Box.of(center, rx * 2.0, 96.0, rz * 2.0);
		List<ShuttlecockEntity> shuttles = serverWorld.getEntitiesByClass(ShuttlecockEntity.class, clearBox, s -> true);
		for (int i = 0; i < shuttles.size(); i++) {
			shuttles.get(i).discardFromMatchCleanup();
		}
		List<PingPongBallEntity> balls = serverWorld.getEntitiesByClass(PingPongBallEntity.class, clearBox, b -> true);
		for (int i = 0; i < balls.size(); i++) {
			balls.get(i).discardFromMatchCleanup();
		}
		List<ItemEntity> drops = serverWorld.getEntitiesByClass(ItemEntity.class, clearBox, d -> MatchBallHelper.isMatchBall(d.getStack()));
		for (int i = 0; i < drops.size(); i++) {
			MatchBallHelper.discardIfMatchBallItemEntity(drops.get(i));
		}
		List<ServerPlayerEntity> players = serverWorld.getEntitiesByClass(ServerPlayerEntity.class, clearBox, p -> !p.isSpectator());
		for (int i = 0; i < players.size(); i++) {
			com.whale.ballsports.core.server.PaddlePoseTracker.get(players.get(i)).pendingBadmintonServeTicks = 0;
		}
	}

	private void clearNoRulesRosters() {
		if (this.world instanceof ServerWorld) {
			ScoreboardMatchRegistry.clearVictoryCelebrationForBoard((ServerWorld) this.world, this);
			reclaimAllMatchBalls((ServerWorld) this.world, false);
		}
		this.noRulesTeamA.clear();
		this.noRulesTeamB.clear();
		this.noRulesPlayersA.clear();
		this.noRulesPlayersB.clear();
		this.noRulesPreviewA.clear();
		this.noRulesPreviewB.clear();
		this.noRulesCountA = 0;
		this.noRulesCountB = 0;
		this.noRulesServeCursorA = 0;
		this.noRulesServeCursorB = 0;
		this.noRulesLockedServerUuid = null;
		this.readyA = false;
		this.readyB = false;
		rebuildNoRulesIndices();
	}

	private void pruneDeadNoRulesMembers(ServerWorld world) {
		if (world == null) {
			return;
		}
		pruneSideList(world, this.noRulesTeamA, this.noRulesPlayersA, this.noRulesPreviewA);
		pruneSideList(world, this.noRulesTeamB, this.noRulesPlayersB, this.noRulesPreviewB);
		rebuildNoRulesIndices();
	}

	private static void pruneSideList(ServerWorld world, List<UUID> team, List<UUID> players, List<String> preview) {
		team.removeIf(uid -> {
			net.minecraft.entity.Entity e = world.getEntity(uid);
			return !(e instanceof LivingEntity) || !e.isAlive();
		});
		players.removeIf(uid -> !team.contains(uid));
		if (preview.isEmpty() && !team.isEmpty()) {
			for (int i = 0; i < team.size() && preview.size() < 4; i++) {
				net.minecraft.entity.Entity e = world.getEntity(team.get(i));
				if (e != null) {
					preview.add(e.getDisplayName().getString());
				}
			}
		}
	}

	private void addToNoRulesTeam(UUID uid, String name, boolean isPlayer, boolean isA) {
		if (uid == null) {
			return;
		}
		clearSlotIfMatch(uid);
		List<UUID> team = isA ? this.noRulesTeamA : this.noRulesTeamB;
		List<UUID> players = isA ? this.noRulesPlayersA : this.noRulesPlayersB;
		List<String> preview = isA ? this.noRulesPreviewA : this.noRulesPreviewB;
		team.add(uid);
		if (isPlayer && !players.contains(uid)) {
			players.add(uid);
		}
		if (preview.size() < 4 && name != null && !name.isEmpty()) {
			preview.add(name);
		}
		rebuildNoRulesIndices();
	}

	private void clearSlotIfMatch(UUID uid) {
		if (uid == null) {
			return;
		}
		if (this.world instanceof ServerWorld) {
			reclaimParticipantUidMatchBalls((ServerWorld) this.world, uid, 0);
		}
		if (this.noRulesSetA.contains(uid) || this.noRulesSetB.contains(uid)) {
			this.noRulesTeamA.remove(uid);
			this.noRulesTeamB.remove(uid);
			this.noRulesPlayersA.remove(uid);
			this.noRulesPlayersB.remove(uid);
			rebuildNoRulesIndices();
		}
		if (uid.equals(this.participantA)) {
			this.participantA = null;
			this.nameA = "";
			this.aIsMaid = false;
			this.readyA = false;
		}
		if (uid.equals(this.participantA2)) {
			this.participantA2 = null;
			this.nameA2 = "";
			this.a2IsMaid = false;
			this.readyA = false;
		}
		if (uid.equals(this.participantB)) {
			this.participantB = null;
			this.nameB = "";
			this.bIsMaid = false;
			this.readyB = false;
		}
		if (uid.equals(this.participantB2)) {
			this.participantB2 = null;
			this.nameB2 = "";
			this.b2IsMaid = false;
			this.readyB = false;
		}
	}

	private void toggleJoinSide(ServerPlayerEntity player, boolean isA, boolean slotOne) {
		if (isMatchActiveOrIntermission()) {
			return;
		}
		UUID uid = player.getUuid();
		if (this.isNoRulesMode()) {
			boolean alreadyInSide = isA ? this.noRulesSetA.contains(uid) : this.noRulesSetB.contains(uid);
			if (alreadyInSide) {
				clearSlotIfMatch(uid);
			} else {
				addToNoRulesTeam(uid, player.getName().getString(), true, isA);
			}
			this.readyA = false;
			this.readyB = false;
			sync();
			return;
		}
		UUID current = isA ? (slotOne ? this.participantA : this.participantA2) : (slotOne ? this.participantB : this.participantB2);
		if (uid.equals(current)) {
			clearSlotIfMatch(uid);
		} else {
			clearSlotIfMatch(uid);
			String pname = player.getName().getString();
			if (isA) {
				if (slotOne) {
					this.participantA = uid;
					this.nameA = pname;
					this.aIsMaid = false;
				} else {
					this.participantA2 = uid;
					this.nameA2 = pname;
					this.a2IsMaid = false;
				}
				this.readyA = false;
			} else {
				if (slotOne) {
					this.participantB = uid;
					this.nameB = pname;
					this.bIsMaid = false;
				} else {
					this.participantB2 = uid;
					this.nameB2 = pname;
					this.b2IsMaid = false;
				}
				this.readyB = false;
			}
		}
		sync();
	}

	private void toggleReadySide(ServerPlayerEntity actor, boolean isA) {
		if (this.phase == PHASE_MATCH_OVER) {
			resetMatch();
		}
		if (this.phase != PHASE_WAITING) {
			return;
		}
		if (this.isNoRulesMode()) {
			if (this.world instanceof ServerWorld) {
				pruneDeadNoRulesMembers((ServerWorld) this.world);
			}
			List<UUID> team = isA ? this.noRulesTeamA : this.noRulesTeamB;
			if (team.isEmpty()) {
				toggleJoinSide(actor, isA, true);
			}
			if (!team.isEmpty()) {
				if (isA) {
					this.readyA = !this.readyA;
				} else {
					this.readyB = !this.readyB;
				}
			}
			tryStartMatch();
			sync();
			return;
		}
		if (isA) {
			if (this.participantA == null && !actor.getUuid().equals(this.participantA2)) {
				toggleJoinSide(actor, true, true);
			} else if (this.doublesMode && this.participantA2 == null
					&& !actor.getUuid().equals(this.participantA)) {
				toggleJoinSide(actor, true, false);
			}
			if (this.doublesMode && (this.participantA == null || this.participantA2 == null)) {
				actor.sendMessage(Text.translatable("message.ballsports.scoreboard.need_two_players").formatted(Formatting.YELLOW), true);
				return;
			}
			if (actor.getUuid().equals(this.participantA) || actor.getUuid().equals(this.participantA2)
					|| this.aIsMaid || this.a2IsMaid) {
				this.readyA = !this.readyA;
			}
		} else {
			if (this.participantB == null && !actor.getUuid().equals(this.participantB2)) {
				toggleJoinSide(actor, false, true);
			} else if (this.doublesMode && this.participantB2 == null
					&& !actor.getUuid().equals(this.participantB)) {
				toggleJoinSide(actor, false, false);
			}
			if (this.doublesMode && (this.participantB == null || this.participantB2 == null)) {
				actor.sendMessage(Text.translatable("message.ballsports.scoreboard.need_two_players").formatted(Formatting.YELLOW), true);
				return;
			}
			if (actor.getUuid().equals(this.participantB) || actor.getUuid().equals(this.participantB2)
					|| this.bIsMaid || this.b2IsMaid) {
				this.readyB = !this.readyB;
			}
		}
		tryStartMatch();
		sync();
	}

	private static final class VenueBounds {
		final Vec3d center;
		final boolean alongX;
		final double halfAlong;
		final double halfAcross;
		final boolean isGiant;

		VenueBounds(Vec3d center, boolean alongX, double halfAlong, double halfAcross, boolean isGiant) {
			this.center = center;
			this.alongX = alongX;
			this.halfAlong = halfAlong;
			this.halfAcross = halfAcross;
			this.isGiant = isGiant;
		}
	}

	private VenueBounds findVenueBounds(ServerWorld world) {
		Vec3d boardPos = Vec3d.ofCenter(this.pos);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, boardPos);
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, boardPos);
		if (this.isBadmintonMode()) {
			if (court != null) {
				return new VenueBounds(court.center, court.alongX, court.halfAlong, court.halfAcrossDoubles, false);
			}
		} else if (court != null && table == null && this.phase == PHASE_WAITING) {
			return new VenueBounds(court.center, court.alongX, court.halfAlong, court.halfAcrossDoubles, false);
		} else if (court != null && table != null && this.phase == PHASE_WAITING
				&& court.center.squaredDistanceTo(boardPos) < table.center.squaredDistanceTo(boardPos)) {
			return new VenueBounds(court.center, court.alongX, court.halfAlong, court.halfAcrossDoubles, false);
		}
		if (table != null) {
			return new VenueBounds(table.center, table.alongX, table.halfAlong, table.halfAcross, table.isGiant);
		}
		if (court != null) {
			return new VenueBounds(court.center, court.alongX, court.halfAlong, court.halfAcrossDoubles, false);
		}
		return null;
	}

	private void bindNearbyMaid(ServerWorld world, ServerPlayerEntity actor, boolean isA, boolean slotOne) {
		if (isMatchActiveOrIntermission()) {
			return;
		}
		if (this.phase == PHASE_MATCH_OVER) {
			resetMatch();
		}
		VenueBounds venue = findVenueBounds(world);
		double rx = venue != null ? (venue.halfAlong + 18.0) * 2.0 : 36.0;
		double rz = venue != null ? (venue.halfAcross + 16.0) * 2.0 : 36.0;
		Box search = Box.of(venue != null ? venue.center : Vec3d.ofCenter(this.pos), rx, 12.0, rz);
		UUID targetCur = isA ? (slotOne ? this.participantA : this.participantA2) : (slotOne ? this.participantB : this.participantB2);
		List<MobEntity> candidates = world.getEntitiesByClass(MobEntity.class, search,
				e -> e.isAlive() && isMobHoldingPaddle(e)
						&& (!isParticipant(e.getUuid()) || e.getUuid().equals(targetCur)));
		if (candidates.isEmpty()) {
			actor.sendMessage(Text.translatable("message.ballsports.scoreboard.no_maid").formatted(Formatting.YELLOW), true);
			return;
		}
		MobEntity best = candidates.get(0);
		double bestDist = best.squaredDistanceTo(Vec3d.ofCenter(this.pos));
		for (MobEntity m : candidates) {
			if (m.getUuid().equals(targetCur)) {
				continue;
			}
			double d = m.squaredDistanceTo(Vec3d.ofCenter(this.pos));
			if (best.getUuid().equals(targetCur) || d < bestDist) {
				bestDist = d;
				best = m;
			}
		}
		UUID uid = best.getUuid();
		String mname = best.getDisplayName().getString();
		clearSlotIfMatch(uid);
		if (isA) {
			if (slotOne) {
				this.participantA = uid;
				this.nameA = mname;
				this.aIsMaid = true;
			} else {
				this.participantA2 = uid;
				this.nameA2 = mname;
				this.a2IsMaid = true;
			}
			this.readyA = false;
		} else {
			if (slotOne) {
				this.participantB = uid;
				this.nameB = mname;
				this.bIsMaid = true;
			} else {
				this.participantB2 = uid;
				this.nameB2 = mname;
				this.b2IsMaid = true;
			}
			this.readyB = false;
		}
		actor.sendMessage(Text.translatable("message.ballsports.scoreboard.bound_maid", mname).formatted(Formatting.GREEN), true);
		boolean wrongTask = this.isBadmintonMode()
				? !ScoreboardMatchRegistry.isMaidInBadmintonTask(best)
				: !ScoreboardMatchRegistry.isMaidInPingPongTask(best);
		if (wrongTask) {
			actor.sendMessage(Text.translatable("message.ballsports.scoreboard.maid_wrong_task", mname).formatted(Formatting.GOLD), false);
		}
		sync();
	}

	/** 按半场一键批量绑定：扫描当前球台/羽毛球场对应半区外延内所有持拍玩家与女仆，无上限全部绑定。 */
	public int batchBindHalfCourt(ServerWorld world, ServerPlayerEntity actor, boolean isA) {
		if (world == null || isMatchActiveOrIntermission()) {
			return 0;
		}
		if (this.phase == PHASE_MATCH_OVER) {
			resetMatch();
		}
		if (this.matchMode != MODE_NO_RULES) {
			this.matchMode = MODE_NO_RULES;
			this.doublesMode = false;
		}
		pruneDeadNoRulesMembers(world);
		VenueBounds venue = findVenueBounds(world);
		Vec3d center = venue != null ? venue.center : Vec3d.ofCenter(this.pos);
		boolean alongX = venue == null || venue.alongX;
		Vec3d uAxis = alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		double halfAlong = venue != null ? venue.halfAlong : 2.5;
		double halfAcross = venue != null ? venue.halfAcross : 1.5;
		double sideSign = isA ? this.sideSignA : -this.sideSignA;
		if (sideSign == 0) {
			sideSign = isA ? -1 : 1;
		}

		Box search = Box.of(center, (halfAlong + 34.0) * 2.0, 12.0, (halfAcross + 26.0) * 2.0);
		List<LivingEntity> all = world.getEntitiesByClass(LivingEntity.class, search,
				e -> e.isAlive() && !e.isSpectator() && isEntityHoldingAnyPaddle(e));
		int added = 0;
		for (int i = 0; i < all.size(); i++) {
			LivingEntity e = all.get(i);
			double relU = e.getPos().subtract(center).dotProduct(uAxis);
			if (relU * sideSign > 0.20) {
				boolean isPlayer = e instanceof PlayerEntity;
				addToNoRulesTeam(e.getUuid(), e.getDisplayName().getString(), isPlayer, isA);
				added++;
			}
		}
		if (isA) {
			this.readyA = false;
		} else {
			this.readyB = false;
		}
		if (actor != null) {
			actor.sendMessage(Text.translatable(
					isA ? "message.ballsports.scoreboard.batch_bound_red" : "message.ballsports.scoreboard.batch_bound_blue",
					added).formatted(added > 0 ? Formatting.GREEN : Formatting.YELLOW), true);
		}
		sync();
		return added;
	}

	/** 供指令绑定 1v1 单打选手并直接开赛（严格启用单打内线判界）。 */
	public void setSinglesPairAndStart(ServerWorld world, LivingEntity pA, LivingEntity pB,
									   int sideSignForA, boolean startImmediately) {
		resetMatch();
		this.matchMode = MODE_SINGLES;
		this.doublesMode = false;
		clearNoRulesRosters();
		if (sideSignForA != 0) {
			this.sideSignA = sideSignForA;
		}
		if (pA != null && pA.isAlive()) {
			this.participantA = pA.getUuid();
			this.nameA = pA.getDisplayName().getString();
			this.aIsMaid = !(pA instanceof PlayerEntity);
		}
		if (pB != null && pB.isAlive()) {
			this.participantB = pB.getUuid();
			this.nameB = pB.getDisplayName().getString();
			this.bIsMaid = !(pB instanceof PlayerEntity);
		}
		if (startImmediately && this.participantA != null && this.participantB != null) {
			this.readyA = true;
			this.readyB = true;
			tryStartMatch();
		}
		sync();
	}

	/** 供导演指令批量写入无规则 50v50 名单并直接准备开赛。 */
	public void setNoRulesRostersAndStart(ServerWorld world, List<LivingEntity> teamA, List<LivingEntity> teamB,
										   int sideSignForA, boolean startImmediately) {
		resetMatch();
		this.matchMode = MODE_NO_RULES;
		this.doublesMode = false;
		clearNoRulesRosters();
		if (sideSignForA != 0) {
			this.sideSignA = sideSignForA;
		}
		for (int i = 0; i < teamA.size(); i++) {
			LivingEntity e = teamA.get(i);
			if (e != null && e.isAlive()) {
				addToNoRulesTeam(e.getUuid(), e.getDisplayName().getString(), e instanceof PlayerEntity, true);
			}
		}
		for (int i = 0; i < teamB.size(); i++) {
			LivingEntity e = teamB.get(i);
			if (e != null && e.isAlive()) {
				addToNoRulesTeam(e.getUuid(), e.getDisplayName().getString(), e instanceof PlayerEntity, false);
			}
		}
		if (startImmediately && !this.noRulesTeamA.isEmpty() && !this.noRulesTeamB.isEmpty()) {
			this.readyA = true;
			this.readyB = true;
			tryStartMatch();
		}
		sync();
	}

	public void switchToNoRulesMode(int preferredTargetPoints) {
		this.matchMode = MODE_NO_RULES;
		this.doublesMode = false;
		if (preferredTargetPoints == 11 || preferredTargetPoints == 21 || preferredTargetPoints == 50) {
			this.targetPoints = preferredTargetPoints;
		}
		sync();
	}

	private static boolean isEntityHoldingAnyPaddle(LivingEntity entity) {
		return isPaddleStack(entity.getMainHandStack()) || isPaddleStack(entity.getOffHandStack());
	}

	private static boolean isMobHoldingPaddle(MobEntity entity) {
		return isPaddleStack(entity.getMainHandStack()) || isPaddleStack(entity.getOffHandStack());
	}

	private static boolean isPaddleStack(net.minecraft.item.ItemStack stack) {
		return !stack.isEmpty() && (MaidPingPongPaddleItem.isAnyMaidPaddle(stack)
				|| stack.getItem() instanceof PingPongPaddleItem
				|| BadmintonRacketItem.isAnyRacket(stack));
	}

	private void tryStartMatch() {
		if (this.isNoRulesMode()) {
			if (this.noRulesTeamA.isEmpty() || this.noRulesTeamB.isEmpty()) {
				return;
			}
		} else {
			if (this.participantA == null || this.participantB == null || this.participantA.equals(this.participantB)) {
				return;
			}
			if (this.isDoublesMode() && (this.participantA2 == null || this.participantB2 == null)) {
				return;
			}
		}
		if (!this.readyA || !this.readyB) {
			return;
		}
		if (this.world instanceof ServerWorld) {
			reclaimAllMatchBalls((ServerWorld) this.world, false);
		}
		this.matchSession = UUID.randomUUID();
		this.matchBallSyncCooldown = 0;
		this.phase = PHASE_PLAYING;
		this.intermissionReason = MatchIntermissionReason.NONE;
		this.intermissionTicksRemaining = 0;
		this.lastBroadcastWholeSecond = -1;
		this.scoreA = 0;
		this.scoreB = 0;
		this.gamesA = 0;
		this.gamesB = 0;
		this.matchInitialServer = 0;
		this.gameInitialServer = 0;
		this.lastPointWinnerIndex = -1;
		this.switchedAtFive = false;
		this.lastPointWinnerIndex = -1;
		this.winnerUuid = null;
		this.winnerName = "";
		this.lastScoredBallUuid = null;
		this.doublesServerUuid = this.participantA;
		this.doublesReceiverUuid = this.participantB;
		this.doublesExpectedHitterUuid = this.participantA;
		initBadmintonDoublesCourts();
		this.rallyHits = 0;
		this.maxRallyHits = 0;
		this.lastShotSpeedBps = 0.0F;
		this.maxShotSpeedBps = 0.0F;
		this.smashScoresA = 0;
		this.smashScoresB = 0;
		calibrateInitialSideSign();
		if (this.isNoRulesMode() && this.world instanceof ServerWorld) {
			this.noRulesServeCursorA = 0;
			this.noRulesServeCursorB = 0;
			lockNoRulesServer((ServerWorld) this.world, true);
		}
		clearParticipantsSmash();
		if (this.world instanceof ServerWorld) {
			ScoreboardMatchRegistry.restoreParticipantsStaminaFull((ServerWorld) this.world, this);
		}
		this.statusNotice = "message.ballsports.scoreboard.started";
		broadcastNearby(Text.translatable("message.ballsports.scoreboard.started",
				getTeamLabelA(), getTeamLabelB(), this.bestOf).formatted(Formatting.GOLD));
		playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 1.2F);
		if (this.world instanceof ServerWorld) {
			int prepSec = getMatchStartPrepSeconds();
			if (prepSec > 0) {
				enterIntermission((ServerWorld) this.world, MatchIntermissionReason.MATCH_START_PREP, prepSec);
			}
			syncMatchBallOwnership((ServerWorld) this.world);
		}
	}

	private void calibrateInitialSideSign() {
		if (!(this.world instanceof ServerWorld)) {
			return;
		}
		ServerWorld serverWorld = (ServerWorld) this.world;
		VenueBounds venue = findVenueBounds(serverWorld);
		if (venue == null) {
			this.sideSignA = -1;
			return;
		}
		Vec3d center = venue.center;
		Vec3d uAxis = venue.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		UUID sampleA = this.isNoRulesMode()
				? (this.noRulesTeamA.isEmpty() ? null : this.noRulesTeamA.get(0))
				: this.participantA;
		UUID sampleB = this.isNoRulesMode()
				? (this.noRulesTeamB.isEmpty() ? null : this.noRulesTeamB.get(0))
				: this.participantB;
		LivingEntity entA = resolveLiving(serverWorld, sampleA);
		LivingEntity entB = resolveLiving(serverWorld, sampleB);
		if (entA != null) {
			double uA = entA.getPos().subtract(center).dotProduct(uAxis);
			if (Math.abs(uA) > 0.25) {
				this.sideSignA = uA >= 0.0 ? 1 : -1;
				return;
			}
		}
		if (entB != null) {
			double uB = entB.getPos().subtract(center).dotProduct(uAxis);
			if (Math.abs(uB) > 0.25) {
				this.sideSignA = uB >= 0.0 ? -1 : 1;
				return;
			}
		}
		this.sideSignA = -1;
	}

	private static LivingEntity resolveLiving(ServerWorld world, UUID uuid) {
		if (uuid == null) {
			return null;
		}
		net.minecraft.entity.Entity e = world.getEntity(uuid);
		return e instanceof LivingEntity ? (LivingEntity) e : null;
	}

	public void resetMatch() {
		if (this.world instanceof ServerWorld) {
			ScoreboardMatchRegistry.clearVictoryCelebrationForBoard((ServerWorld) this.world, this);
			ScoreboardMatchRegistry.restoreParticipantsStaminaFull((ServerWorld) this.world, this);
			reclaimAllMatchBalls((ServerWorld) this.world, false);
		}
		this.matchSession = null;
		this.phase = PHASE_WAITING;
		this.intermissionReason = MatchIntermissionReason.NONE;
		this.intermissionTicksRemaining = 0;
		this.lastBroadcastWholeSecond = -1;
		this.readyA = false;
		this.readyB = false;
		this.scoreA = 0;
		this.scoreB = 0;
		this.gamesA = 0;
		this.gamesB = 0;
		this.switchedAtFive = false;
		this.lastPointWinnerIndex = -1;
		this.winnerUuid = null;
		this.winnerName = "";
		this.statusNotice = "";
		this.lastScoredBallUuid = null;
		this.doublesServerUuid = null;
		this.doublesReceiverUuid = null;
		this.doublesExpectedHitterUuid = null;
		this.badmintonRightA = null;
		this.badmintonLeftA = null;
		this.badmintonRightB = null;
		this.badmintonLeftB = null;
		this.noRulesLockedServerUuid = null;
		this.rallyHits = 0;
		this.maxRallyHits = 0;
		this.lastShotSpeedBps = 0.0F;
		this.maxShotSpeedBps = 0.0F;
		this.smashScoresA = 0;
		this.smashScoresB = 0;
		clearParticipantsSmash();
		sync();
	}

	public void recordMatchHit(double speedBps) {
		if (this.phase != PHASE_PLAYING) {
			return;
		}
		this.rallyHits++;
		if (this.rallyHits > this.maxRallyHits) {
			this.maxRallyHits = this.rallyHits;
		}
		float spd = (float) Math.max(0.0, speedBps);
		this.lastShotSpeedBps = spd;
		if (spd > this.maxShotSpeedBps) {
			this.maxShotSpeedBps = spd;
		}
		sync();
	}

	public void notifyParticipantDisconnected(String playerName) {
		if (this.phase != PHASE_PLAYING) {
			return;
		}
		broadcastNearby(Text.translatable("message.ballsports.scoreboard.player_left", playerName).formatted(Formatting.RED));
		playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_BASS.value(), 0.85F);
	}

	private void clearParticipantsSmash() {
		if (!(this.world instanceof ServerWorld)) {
			return;
		}
		ServerWorld serverWorld = (ServerWorld) this.world;
		if (this.isNoRulesMode()) {
			for (int i = 0; i < this.noRulesTeamA.size(); i++) {
				ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.noRulesTeamA.get(i));
			}
			for (int i = 0; i < this.noRulesTeamB.size(); i++) {
				ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.noRulesTeamB.get(i));
			}
			return;
		}
		ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.participantA);
		ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.participantB);
		if (this.isDoublesMode()) {
			ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.participantA2);
			ScoreboardMatchRegistry.clearParticipantSmash(serverWorld, this.participantB2);
		}
	}

	/** 由球裁判触发：本回合无异议分出胜负。 */
	public void awardPointBySideSign(UUID ballUuid, int winnerTableSideSign, String reasonKey) {
		awardPointBySideSign(ballUuid, winnerTableSideSign, reasonKey, false);
	}

	/** 由球裁判触发：本回合无异议分出胜负（可记录是否必杀得分并触发战报/成就/特效）。 */
	public void awardPointBySideSign(UUID ballUuid, int winnerTableSideSign, String reasonKey, boolean fromSmash) {
		if (this.phase != PHASE_PLAYING || !(this.world instanceof ServerWorld) || winnerTableSideSign == 0) {
			// 【静默丢弃是排查地狱】这两个条件里任何一个不满足，这一分就凭空消失了。
			// 记一行痕迹（日志 + NBT），下次实测直接看是哪一条挡的。
			noteJudge("丢弃 " + reasonKey + " → phase=" + this.phase + " playing=" + PHASE_PLAYING
					+ " 胜方侧=" + winnerTableSideSign);
			return;
		}
		if (ballUuid != null && ballUuid.equals(this.lastScoredBallUuid)) {
			noteJudge("丢弃 " + reasonKey + " → 同一颗球已经判过分了");
			return;
		}
		this.lastScoredBallUuid = ballUuid;
		ServerWorld serverWorld = (ServerWorld) this.world;

		boolean pointToA = (winnerTableSideSign == this.sideSignA);
		this.lastPointWinnerIndex = pointToA ? 0 : 1;
		if (pointToA) {
			this.scoreA++;
			if (fromSmash) {
				this.smashScoresA++;
			}
		} else {
			this.scoreB++;
			if (fromSmash) {
				this.smashScoresB++;
			}
		}
		this.rallyHits = 0;
		if (fromSmash) {
			grantTeamAdvancement(serverWorld, pointToA, "smash_score");
		}
		String scorerName = pointToA ? getTeamLabelA() : getTeamLabelB();
		this.statusNotice = "message.ballsports.scoreboard.point";
		noteJudge("判分 " + reasonKey + " 胜方侧=" + winnerTableSideSign
				+ " → " + scorerName + "（A 侧=" + this.sideSignA + "）"
				+ " 比分 " + this.scoreA + ":" + this.scoreB);
		playTableSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, pointToA ? 1.15F : 1.0F);

		int winPts = this.getTargetPoints();
		int targetGames = (this.bestOf + 1) / 2;
		boolean decidingGame = (this.gamesA == targetGames - 1 && this.gamesB == targetGames - 1);
		boolean wonByLead = (this.scoreA >= winPts || this.scoreB >= winPts) && Math.abs(this.scoreA - this.scoreB) >= 2;
		boolean wonByBadmintonCap = this.isBadmintonMode() && winPts <= 21
				&& (this.scoreA >= SportType.BADMINTON.winPointsCap || this.scoreB >= SportType.BADMINTON.winPointsCap)
				&& this.scoreA != this.scoreB;
		if (wonByLead || wonByBadmintonCap) {
			boolean aWonGame = this.scoreA > this.scoreB;
			if (aWonGame) {
				this.gamesA++;
			} else {
				this.gamesB++;
			}
			String gameWinner = aWonGame ? getTeamLabelA() : getTeamLabelB();
			if (this.gamesA >= targetGames || this.gamesB >= targetGames) {
				this.phase = PHASE_MATCH_OVER;
				this.winnerUuid = aWonGame
						? (this.isNoRulesMode() && !this.noRulesTeamA.isEmpty() ? this.noRulesTeamA.get(0) : this.participantA)
						: (this.isNoRulesMode() && !this.noRulesTeamB.isEmpty() ? this.noRulesTeamB.get(0) : this.participantB);
				this.winnerName = gameWinner;
				this.readyA = false;
				this.readyB = false;
				this.statusNotice = "message.ballsports.scoreboard.match_won";
				clearParticipantsSmash();
				broadcastNearby(Text.translatable("message.ballsports.scoreboard.match_won",
						gameWinner, this.gamesA, this.gamesB).formatted(Formatting.GOLD));
				broadcastChatNearby(Text.translatable("message.ballsports.scoreboard.match_stats",
						this.maxRallyHits, String.format("%.1f", this.maxShotSpeedBps),
						this.smashScoresA + this.smashScoresB).formatted(Formatting.AQUA));
				playTableSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F);
				spawnCelebrationEffects(serverWorld, true);
				ScoreboardMatchRegistry.triggerVictoryCelebration(serverWorld, this, aWonGame, 140);
				grantMatchWinAdvancements(serverWorld, aWonGame);
				reclaimAllMatchBalls(serverWorld, false);
				this.matchSession = null;
			} else {
				broadcastNearby(Text.translatable("message.ballsports.scoreboard.game_won",
						gameWinner, this.scoreA, this.scoreB, this.gamesA, this.gamesB).formatted(Formatting.GREEN));
				this.scoreA = 0;
				this.scoreB = 0;
				this.switchedAtFive = false;
				this.lastPointWinnerIndex = -1;
				this.sideSignA = -this.sideSignA;
				this.gameInitialServer = this.isBadmintonMode()
						? (aWonGame ? 0 : 1)
						: ((this.matchInitialServer + this.gamesA + this.gamesB) & 1);
				if (isRefillStaminaBetweenGames()) {
					ScoreboardMatchRegistry.restoreParticipantsStaminaFull(serverWorld, this);
				}
				if (this.isBadmintonMode()) {
					broadcastNearby(Text.translatable("message.ballsports.scoreboard.badminton_switch_sides").formatted(Formatting.AQUA));
				}
				if (this.doublesMode) {
					if (this.isBadmintonMode()) {
						initBadmintonDoublesCourts();
						resolveDoublesServeAndReceiveForBadminton(this.gameInitialServer);
					} else {
						this.doublesServerUuid = (this.gameInitialServer == 0) ? this.participantA : this.participantB;
						this.doublesReceiverUuid = (this.gameInitialServer == 0) ? this.participantB : this.participantA;
						this.doublesExpectedHitterUuid = this.doublesServerUuid;
					}
				}
				if (this.isNoRulesMode()) {
					lockNoRulesServer(serverWorld, true);
				}
				clearParticipantsSmash();
				this.statusNotice = "message.ballsports.scoreboard.game_won";
				playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), 1.1F);
				spawnCelebrationEffects(serverWorld, false);
				enterIntermission(serverWorld, MatchIntermissionReason.BETWEEN_GAMES_SIDE_SWITCH, getGameBreakSwitchSeconds());
			}
		} else {
			if (this.doublesMode) {
				if (this.isBadmintonMode()) {
					int prevSrvSide = (this.doublesServerUuid != null
							&& (this.doublesServerUuid.equals(this.participantA) || this.doublesServerUuid.equals(this.participantA2))) ? 0 : 1;
					int winnerSideIdx = pointToA ? 0 : 1;
					if (winnerSideIdx == prevSrvSide) {
						// BWF 21 分制双打规则：仅原发球方得分时由发球方两人对调左右发球区（接发球方不动）
						if (winnerSideIdx == 0) {
							UUID tmp = this.badmintonRightA;
							this.badmintonRightA = this.badmintonLeftA;
							this.badmintonLeftA = tmp;
						} else {
							UUID tmp = this.badmintonRightB;
							this.badmintonRightB = this.badmintonLeftB;
							this.badmintonLeftB = tmp;
						}
					}
					resolveDoublesServeAndReceiveForBadminton(winnerSideIdx);
				} else {
					int total = this.scoreA + this.scoreB;
					boolean serviceChanged = (total > 20) || (total % 2 == 0);
					if (serviceChanged) {
						UUID oldServer = this.doublesServerUuid;
						this.doublesServerUuid = this.doublesReceiverUuid;
						this.doublesReceiverUuid = getPartnerUuid(oldServer);
					}
				}
			}
			int badSwitch = (winPts == 21) ? 11 : Math.max(1, (int) Math.ceil(winPts / 2.0));
			int ppSwitch = (winPts == 11) ? 5 : Math.max(1, (int) Math.ceil(winPts / 2.0));
			boolean doPingPongSwitch = decidingGame && !this.switchedAtFive && !this.isBadmintonMode()
					&& (this.scoreA == ppSwitch || this.scoreB == ppSwitch);
			boolean doBadmintonSwitch = decidingGame && !this.switchedAtFive && this.isBadmintonMode()
					&& (this.scoreA == badSwitch || this.scoreB == badSwitch);
			boolean midGameSwitched = false;
			if (doPingPongSwitch || doBadmintonSwitch) {
				this.switchedAtFive = true;
				this.sideSignA = -this.sideSignA;
				midGameSwitched = true;
				if (this.isBadmintonMode()) {
					broadcastNearby(Text.translatable("message.ballsports.scoreboard.badminton_switch_sides").formatted(Formatting.AQUA));
				} else if (this.doublesMode) {
					// 国际乒联双打规则：决胜局先到换边分后，接发球方对调接发球次序
					UUID swappedRcv = getPartnerUuid(this.doublesReceiverUuid);
					if (swappedRcv != null) {
						this.doublesReceiverUuid = swappedRcv;
					}
					broadcastNearby(Text.translatable("message.ballsports.scoreboard.doubles_switch_at_five").formatted(Formatting.AQUA));
				} else {
					broadcastNearby(Text.translatable("message.ballsports.scoreboard.switch_at_five").formatted(Formatting.AQUA));
				}
			}
			if (this.doublesMode) {
				this.doublesExpectedHitterUuid = this.doublesServerUuid;
			}
			if (this.isNoRulesMode()) {
				lockNoRulesServer(serverWorld, true);
			}
			// 每一小局（每一分）结束都立即刷新双方必杀累计条
			clearParticipantsSmash();
			broadcastNearby(Text.translatable("message.ballsports.scoreboard.point",
					scorerName, this.scoreA, this.scoreB, getCurrentServerName(), getRemainingServes())
					.formatted(Formatting.WHITE));
			if (midGameSwitched) {
				enterIntermission(serverWorld, MatchIntermissionReason.MID_GAME_SIDE_SWITCH, getMidGameSwitchSeconds());
			}
		}
		if (this.phase == PHASE_PLAYING || this.phase == PHASE_INTERMISSION) {
			syncMatchBallOwnership(serverWorld);
		}
		sync();
	}

	/** 擦网重发（Let）：发球擦网后仍落入对方半台，记重发不计分。 */
	public void reportLet(UUID ballUuid) {
		if (this.phase != PHASE_PLAYING || (ballUuid != null && ballUuid.equals(this.lastScoredBallUuid))) {
			return;
		}
		this.lastScoredBallUuid = ballUuid;
		if (this.doublesMode) {
			this.doublesExpectedHitterUuid = this.doublesServerUuid;
		}
		this.statusNotice = "message.ballsports.scoreboard.let";
		broadcastNearby(Text.translatable("message.ballsports.scoreboard.let").formatted(Formatting.YELLOW));
		playTableSound(SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1.35F);
		sync();
	}

	private void grantTeamAdvancement(ServerWorld world, boolean teamA, String advId) {
		if (this.isNoRulesMode()) {
			List<UUID> players = teamA ? this.noRulesPlayersA : this.noRulesPlayersB;
			for (int i = 0; i < players.size(); i++) {
				grantIfPlayer(world, players.get(i), advId);
			}
			return;
		}
		UUID u1 = teamA ? this.participantA : this.participantB;
		UUID u2 = teamA ? this.participantA2 : this.participantB2;
		grantIfPlayer(world, u1, advId);
		grantIfPlayer(world, u2, advId);
	}

	private static void grantIfPlayer(ServerWorld world, UUID uuid, String advId) {
		if (uuid == null || world.getServer() == null) {
			return;
		}
		ServerPlayerEntity player = world.getServer().getPlayerManager().getPlayer(uuid);
		if (player != null) {
			com.whale.ballsports.core.util.BallSportsAdvancements.grant(player, advId);
		}
	}

	private void grantMatchWinAdvancements(ServerWorld world, boolean aWon) {
		grantTeamAdvancement(world, aWon, "win_match");
		if (this.doublesMode) {
			grantTeamAdvancement(world, aWon, "win_doubles");
		}
		UUID loser1 = aWon ? this.participantB : this.participantA;
		UUID loser2 = aWon ? this.participantB2 : this.participantA2;
		boolean beatLunatic = isLunaticEntity(world, loser1) || isLunaticEntity(world, loser2);
		if (beatLunatic) {
			grantTeamAdvancement(world, aWon, "defeat_lunatic_maid");
		}
		boolean beatGodlike = isGodlikeEntity(world, loser1) || isGodlikeEntity(world, loser2);
		if (beatGodlike) {
			grantTeamAdvancement(world, aWon, "defeat_godlike_maid");
		}
	}

	private static boolean isLunaticEntity(ServerWorld world, UUID uuid) {
		if (uuid == null) {
			return false;
		}
		net.minecraft.entity.Entity entity = world.getEntity(uuid);
		return entity instanceof MobEntity && ScoreboardMatchRegistry.isLunaticMaid((MobEntity) entity);
	}

	private static boolean isGodlikeEntity(ServerWorld world, UUID uuid) {
		if (uuid == null) {
			return false;
		}
		net.minecraft.entity.Entity entity = world.getEntity(uuid);
		return entity instanceof MobEntity && ScoreboardMatchRegistry.isGodlikeMaid((MobEntity) entity);
	}

	private void spawnCelebrationEffects(ServerWorld world, boolean matchOver) {
		VenueBounds venue = findVenueBounds(world);
		Vec3d center = venue != null
				? venue.center.add(0.0, venue.isGiant ? 2.2 : 1.1, 0.0)
				: Vec3d.ofCenter(this.pos).add(0.0, 1.1, 0.0);
		double spread = venue != null && (venue.isGiant || this.isBadmintonMode()) ? 4.5 : 1.4;
		world.spawnParticles(net.minecraft.particle.ParticleTypes.FIREWORK,
				center.x, center.y, center.z, matchOver ? 42 : 18, spread, 0.9, spread, 0.08);
		world.spawnParticles(net.minecraft.particle.ParticleTypes.HAPPY_VILLAGER,
				this.pos.getX() + 0.5, this.pos.getY() + 1.1, this.pos.getZ() + 0.5,
				matchOver ? 24 : 10, 0.6, 0.5, 0.6, 0.04);
	}

	private void broadcastChatNearby(Text message) {
		if (!(this.world instanceof ServerWorld)) {
			return;
		}
		Box box = Box.of(Vec3d.ofCenter(this.pos), 28.0, 14.0, 28.0);
		for (PlayerEntity p : ((ServerWorld) this.world).getEntitiesByClass(PlayerEntity.class, box, e -> !e.isSpectator())) {
			p.sendMessage(message, false);
		}
	}

	/**
	 * 双打回合击球顺序裁判（严格遵循 发球人 → 接发球人 → 发球人同伴 → 接发球人同伴 循环）。
	 * 返回 true 表示合法击球并推进轮次；返回 false 表示次序违例且已判对方得分。
	 */
	public boolean handleDoublesBallHit(com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity ball, UUID hitterUuid, boolean wasServe) {
		if (this.phase != PHASE_PLAYING || !this.doublesMode || hitterUuid == null || !isParticipant(hitterUuid)) {
			return true;
		}
		if (wasServe) {
			this.doublesExpectedHitterUuid = this.doublesReceiverUuid;
			sync();
			return true;
		}
		if (this.doublesExpectedHitterUuid != null && !hitterUuid.equals(this.doublesExpectedHitterUuid)) {
			int hitterSide = assignedSideSign(hitterUuid);
			broadcastNearby(Text.translatable("message.ballsports.scoreboard.doubles_order_fault",
					nameOf(hitterUuid), getDoublesExpectedHitterName()).formatted(Formatting.RED));
			if (hitterSide != 0) {
				awardPointBySideSign(ball != null ? ball.getUuid() : null, -hitterSide, "doubles_order");
			}
			return false;
		}
		if (hitterUuid.equals(this.doublesServerUuid)) {
			this.doublesExpectedHitterUuid = this.doublesReceiverUuid;
		} else if (hitterUuid.equals(this.doublesReceiverUuid)) {
			this.doublesExpectedHitterUuid = getPartnerUuid(this.doublesServerUuid);
		} else if (hitterUuid.equals(getPartnerUuid(this.doublesServerUuid))) {
			this.doublesExpectedHitterUuid = getPartnerUuid(this.doublesReceiverUuid);
		} else {
			this.doublesExpectedHitterUuid = this.doublesServerUuid;
		}
		sync();
		return true;
	}

	private void broadcastNearby(Text message) {
		if (!(this.world instanceof ServerWorld)) {
			return;
		}
		Box box = Box.of(Vec3d.ofCenter(this.pos), 28.0, 14.0, 28.0);
		for (PlayerEntity p : ((ServerWorld) this.world).getEntitiesByClass(PlayerEntity.class, box, e -> !e.isSpectator())) {
			p.sendMessage(message, true);
		}
	}

	private void playTableSound(net.minecraft.sound.SoundEvent sound, float pitch) {
		if (this.world != null) {
			this.world.playSound(null, this.pos, sound, SoundCategory.BLOCKS, 0.75F, pitch);
		}
	}

	public void tickMatchBallOwnership(ServerWorld serverWorld) {
		if (serverWorld == null || !isMatchActiveOrIntermission()) {
			return;
		}
		if (this.matchBallSyncCooldown > 0) {
			this.matchBallSyncCooldown--;
			return;
		}
		this.matchBallSyncCooldown = 10;
		syncMatchBallOwnership(serverWorld);
	}

	/**
	 * 维护整场比赛单球配发上限与发球权切换防堆积：
	 * 1) 回收所有非当前发球手的多余/过期比赛专用球；
	 * 2) 当前发球手在无场上活球且未自带普通球时维持最多 1 颗带本场标记的比赛专用球。
	 */
	public void syncMatchBallOwnership(ServerWorld serverWorld) {
		if (serverWorld == null || !isMatchActiveOrIntermission() || this.matchSession == null) {
			return;
		}
		Item expectedItem = this.isBadmintonMode() ? ModItems.SHUTTLECOCK : ModItems.PINGPONG_BALL;
		Box venueBox = buildVenueMatchCleanupBox(serverWorld);
		boolean liveMatchBallInVenue = hasLiveMatchProjectile(serverWorld, venueBox);
		LivingEntity currentServer = resolveCurrentServerEntity(serverWorld);
		UUID serverUuid = currentServer != null ? currentServer.getUuid() : null;
		int serverKeepCap = liveMatchBallInVenue ? 0 : 1;

		List<UUID> participants = new ArrayList<UUID>();
		collectParticipantUuids(participants);
		for (int i = 0; i < participants.size(); i++) {
			UUID uid = participants.get(i);
			Entity ent = resolveLoadedParticipantEntity(serverWorld, uid);
			if (ent instanceof LivingEntity) {
				int maxKeep = (serverUuid != null && serverUuid.equals(uid)) ? serverKeepCap : 0;
				ScoreboardMatchRegistry.reclaimEntityMatchBalls(
						(LivingEntity) ent, this.pos, this.matchSession, false, maxKeep);
			}
		}
		if (serverWorld.getServer() != null) {
			for (ServerPlayerEntity p : serverWorld.getServer().getPlayerManager().getPlayerList()) {
				int maxKeep = (serverUuid != null && serverUuid.equals(p.getUuid())) ? serverKeepCap : 0;
				MatchBallHelper.reclaimPlayerMatchBalls(p, this.pos, this.matchSession, false, maxKeep);
			}
		}
		ScoreboardMatchRegistry.reclaimNearbyMaidsInBox(
				serverWorld, venueBox, this.pos, this.matchSession, false,
				liveMatchBallInVenue ? null : serverUuid);

		boolean shouldSupply = (this.phase == PHASE_PLAYING)
				|| (this.phase == PHASE_INTERMISSION && this.intermissionReason == MatchIntermissionReason.MATCH_START_PREP);
		if (shouldSupply && !liveMatchBallInVenue && currentServer != null && currentServer.isAlive()) {
			int curCount = ScoreboardMatchRegistry.countMatchBallsForSession(currentServer, this.pos, this.matchSession);
			if (curCount == 0 && !ScoreboardMatchRegistry.hasAnyNormalBallInHandsOrMaid(currentServer, expectedItem)) {
				ItemStack matchBall = MatchBallHelper.createMatchBall(expectedItem, 1, this.pos, this.matchSession);
				ScoreboardMatchRegistry.giveMatchBallToParticipant(currentServer, matchBall);
			}
		}
	}

	/**
	 * 全退出路径主动回收本场发放的所有比赛专用球（玩家含指针、女仆含背包、场上活球、地面掉落物），
	 * 严格忽略不带比赛专用标记的玩家普通球。
	 */
	public void reclaimAllMatchBalls(ServerWorld serverWorld) {
		reclaimAllMatchBalls(serverWorld, false);
	}

	private void reclaimAllMatchBalls(ServerWorld serverWorld, boolean unloadingChunk) {
		if (serverWorld == null) {
			return;
		}
		if (serverWorld.getServer() != null) {
			for (ServerPlayerEntity p : serverWorld.getServer().getPlayerManager().getPlayerList()) {
				MatchBallHelper.reclaimPlayerMatchBalls(p, this.pos, this.matchSession, false, 0);
			}
		}
		List<UUID> participants = new ArrayList<UUID>();
		collectParticipantUuids(participants);
		for (int i = 0; i < participants.size(); i++) {
			UUID uid = participants.get(i);
			Entity ent = resolveLoadedParticipantEntity(serverWorld, uid);
			if (ent instanceof LivingEntity) {
				ScoreboardMatchRegistry.reclaimEntityMatchBalls(
						(LivingEntity) ent, this.pos, this.matchSession, false, 0);
			}
		}
		if (unloadingChunk) {
			return;
		}
		Box venueBox = buildVenueMatchCleanupBox(serverWorld);
		ScoreboardMatchRegistry.reclaimNearbyMaidsInBox(
				serverWorld, venueBox, this.pos, this.matchSession, false, null);
		List<ShuttlecockEntity> shuttles = serverWorld.getEntitiesByClass(
				ShuttlecockEntity.class, venueBox,
				s -> s != null && !s.isRemoved() && (s.isMatchBall() || this.pos.equals(s.getMatchBoardPos())));
		for (int i = 0; i < shuttles.size(); i++) {
			ShuttlecockEntity s = shuttles.get(i);
			if (s.isMatchBall()) {
				s.discard();
			}
		}
		List<PingPongBallEntity> balls = serverWorld.getEntitiesByClass(
				PingPongBallEntity.class, venueBox,
				b -> b != null && !b.isRemoved() && (b.isMatchBall() || this.pos.equals(b.getMatchBoardPos())));
		for (int i = 0; i < balls.size(); i++) {
			PingPongBallEntity b = balls.get(i);
			if (b.isMatchBall()) {
				b.discard();
			}
		}
		List<ItemEntity> drops = serverWorld.getEntitiesByClass(
				ItemEntity.class, venueBox, d -> MatchBallHelper.isMatchBall(d.getStack()));
		for (int i = 0; i < drops.size(); i++) {
			MatchBallHelper.discardIfMatchBallItemEntity(drops.get(i));
		}
	}

	private void reclaimParticipantUidMatchBalls(ServerWorld serverWorld, UUID uid, int maxKeep) {
		Entity ent = resolveLoadedParticipantEntity(serverWorld, uid);
		if (ent instanceof LivingEntity) {
			ScoreboardMatchRegistry.reclaimEntityMatchBalls(
					(LivingEntity) ent, this.pos, this.matchSession, false, maxKeep);
		}
	}

	private static Entity resolveLoadedParticipantEntity(ServerWorld serverWorld, UUID uid) {
		if (serverWorld == null || uid == null) {
			return null;
		}
		if (serverWorld.getServer() != null) {
			ServerPlayerEntity p = serverWorld.getServer().getPlayerManager().getPlayer(uid);
			if (p != null) {
				return p;
			}
		}
		return serverWorld.getEntity(uid);
	}

	private void collectParticipantUuids(List<UUID> out) {
		if (this.isNoRulesMode()) {
			out.addAll(this.noRulesTeamA);
			out.addAll(this.noRulesTeamB);
			return;
		}
		if (this.participantA != null) {
			out.add(this.participantA);
		}
		if (this.participantB != null) {
			out.add(this.participantB);
		}
		if (this.doublesMode) {
			if (this.participantA2 != null) {
				out.add(this.participantA2);
			}
			if (this.participantB2 != null) {
				out.add(this.participantB2);
			}
		}
	}

	private Box buildVenueMatchCleanupBox(ServerWorld serverWorld) {
		VenueBounds venue = findVenueBounds(serverWorld);
		Vec3d center = venue != null ? venue.center : Vec3d.ofCenter(this.pos);
		double rx = venue != null ? venue.halfAlong + 28.0 : 32.0;
		double rz = venue != null ? venue.halfAcross + 24.0 : 32.0;
		return Box.of(center, rx * 2.0, 96.0, rz * 2.0);
	}

	private boolean hasLiveMatchProjectile(ServerWorld serverWorld, Box venueBox) {
		List<ShuttlecockEntity> shuttles = serverWorld.getEntitiesByClass(
				ShuttlecockEntity.class, venueBox,
				s -> s != null && !s.isRemoved()
						&& (s.isMatchBall() || (!s.isPointEnded() && !s.isReturning())));
		if (!shuttles.isEmpty()) {
			return true;
		}
		List<PingPongBallEntity> balls = serverWorld.getEntitiesByClass(
				PingPongBallEntity.class, venueBox,
				b -> b != null && !b.isRemoved()
						&& (b.isMatchBall() || (!b.isPointEnded() && !b.isReturning())));
		return !balls.isEmpty();
	}

	private void sync() {
		this.markDirty();
		if (this.world != null && !this.world.isClient) {
			BlockState state = this.getCachedState();
			this.world.updateListeners(this.pos, state, state, Block.NOTIFY_ALL);
		}
	}
}
