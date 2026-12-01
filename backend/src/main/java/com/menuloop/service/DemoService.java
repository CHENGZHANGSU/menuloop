package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.Role;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Family;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.domain.model.Vote;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.FamilyRepository;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealConsumptionRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.ShoppingListRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import com.menuloop.repository.VoteRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 演示数据服务（需求 A07）。
 *
 * <p><b>为什么演示账号必须自带数据</b>：评委打开链接如果看到空库，
 * 就等于验收项 13「评委无需安装软件，通过演示账号即可体验核心流程」失败。
 *
 * <p><b>幂等策略</b>：只在「演示家庭不存在」时初始化。
 * <ul>
 *   <li>H2 内存库：每次启动都是空库 → 每次重建</li>
 *   <li>Neon：仅首次部署时初始化，之后重启不会重复插入（保护评委产生的真实数据）</li>
 * </ul>
 *
 * <p><b>种子数据刻意覆盖每条验收标准的可验证场景</b>：
 * <table border="1">
 *   <tr><th>数据</th><th>对应验收项</th></tr>
 *   <tr><td>3 名成员（1 ADMIN + 2 MEMBER）</td><td>验收 1「至少 3 个账号共享家庭数据」+ 投票门槛（≥2 人）</td></tr>
 *   <tr><td>3 个临期批次 + 1 个过期批次</td><td>验收 2 临期识别、首页 B02、清仓看板 C05</td></tr>
 *   <tr><td>含花生的菜品 + 花生过敏成员</td><td>验收 4 / D05 / E04 硬性否决</td></tr>
 *   <tr><td>历史 NEVER + 吃腻 评价</td><td>验收 8「第二轮推荐体现第一轮评价」</td></tr>
 *   <tr><td>一个 VOTING 周期 + 已有 2 人投票</td><td>评委进入即可投票，且门槛已满足</td></tr>
 * </table>
 *
 * <p><b>过期批次如何绕过校验</b>：契约 v1.1 规定 API 层拒绝 {@code expiryDate < today}（{@code 40006}），
 * 但种子器/测试夹具需要构造已过期批次。此处<b>直接写仓储</b>，不走 API 校验 —— 契约已批准该方式。
 */
@Service
public class DemoService {

    private static final Logger log = LoggerFactory.getLogger(DemoService.class);

    // ---------- 演示账号常量（契约 08 §3.3） ----------

    /** 演示家庭邀请码固定值，便于评委/文档引用。 */
    public static final String DEMO_INVITE_CODE = "DEMO01";

    /** 演示家庭名。 */
    public static final String DEMO_FAMILY_NAME = "The Demo Family";

    /** 演示管理员登录名。 */
    public static final String DEMO_USERNAME = "demo";

    /** 演示管理员邮箱；登录接口同时支持用邮箱登录。 */
    public static final String DEMO_EMAIL = "demo@menuloop.app";

    /** 演示密码（公开的固定密码，仅用于演示家庭）。 */
    public static final String DEMO_PASSWORD = "Demo1234";

    private final FamilyRepository familyRepository;
    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final IngredientRepository ingredientRepository;
    private final RecipeRepository recipeRepository;
    private final BatchRepository batchRepository;
    private final MenuCycleRepository cycleRepository;
    private final VoteRepository voteRepository;
    private final MenuRepository menuRepository;
    private final MealRepository mealRepository;
    private final MealConsumptionRepository consumptionRepository;
    private final ShoppingListRepository shoppingListRepository;
    private final FeedbackRepository feedbackRepository;
    private final TasteMemoryRepository tasteMemoryRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * 直接操作 EntityManager：{@code reset()} 需要在「删除」与「重建」之间
     * 强制 flush + clear，绕开 Hibernate ActionQueue 的 INSERT→DELETE 排序陷阱。
     * 详见 {@link #reset()} 内的注释。
     */
    @PersistenceContext
    private EntityManager entityManager;

    public DemoService(FamilyRepository familyRepository, UserRepository userRepository,
                       UserPreferencesRepository preferencesRepository,
                       IngredientRepository ingredientRepository, RecipeRepository recipeRepository,
                       BatchRepository batchRepository, MenuCycleRepository cycleRepository,
                       VoteRepository voteRepository, MenuRepository menuRepository,
                       MealRepository mealRepository, MealConsumptionRepository consumptionRepository,
                       ShoppingListRepository shoppingListRepository, FeedbackRepository feedbackRepository,
                       TasteMemoryRepository tasteMemoryRepository, PasswordEncoder passwordEncoder) {
        this.familyRepository = familyRepository;
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
        this.ingredientRepository = ingredientRepository;
        this.recipeRepository = recipeRepository;
        this.batchRepository = batchRepository;
        this.cycleRepository = cycleRepository;
        this.voteRepository = voteRepository;
        this.menuRepository = menuRepository;
        this.mealRepository = mealRepository;
        this.consumptionRepository = consumptionRepository;
        this.shoppingListRepository = shoppingListRepository;
        this.feedbackRepository = feedbackRepository;
        this.tasteMemoryRepository = tasteMemoryRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * 初始化演示数据（幂等）。
     *
     * <p>只在「演示家庭不存在」时创建；已存在则跳过，返回 {@code false}。
     *
     * @return true = 本次真的创建了数据；false = 已存在，跳过
     */
    @Transactional
    public boolean seed() {
        Optional<Family> existing = familyRepository.findFirstByDemoTrue();
        if (existing.isPresent()) {
            log.info("[Demo] 演示家庭已存在（id={}），跳过初始化", existing.get().getId());
            return false;
        }
        buildDemoData();
        return true;
    }

    /**
     * 重置演示数据（{@code POST /api/demo/reset}）。
     *
     * <h3>为什么保留家庭与用户的 ID（方案 A）</h3>
     * reset 的语义是「重置<b>数据</b>」，不是「重建<b>账号</b>」。
     * 若删除并重建用户，{@code userId} 会变，而 JWT 里存的是旧 userId，
     * {@code AuthInterceptor} 回库查不到 → 调用者<b>当场被踢出登录</b>。
     * 用户点「重置演示数据」却被登出，是很糟的体验。
     *
     * <p>因此这里<b>复用现有家庭与成员行</b>（ID 不变，token 继续有效），
     * 只清空并重建业务数据（库存/菜品引用/周期/投票/菜单/评价/记忆）。
     * 顺带也绕开了「Hibernate ActionQueue 按 INSERT→DELETE 排序」导致的唯一约束冲突。
     *
     * @return true = 重置完成
     */
    @Transactional
    public boolean reset() {
        Optional<Family> existing = familyRepository.findFirstByDemoTrue();
        if (existing.isEmpty()) {
            // 尚不存在 → 直接初始化
            buildDemoData();
            return true;
        }

        String familyId = existing.get().getId();
        log.info("[Demo] 重置演示家庭 {}（保留家庭与成员 ID，token 继续有效）", familyId);

        clearBusinessData(familyId);

        // 必须 flush + clear：删除与随后的重建在同一个事务里，
        // 不清空一级缓存的话，重建时读到的是被删的旧实体快照。
        entityManager.flush();
        entityManager.clear();

        buildDemoData();
        return true;
    }

    // ==================================================================
    // 核心：构建 / 清理
    // ==================================================================

    /**
     * 构建演示数据：家庭与成员「存在即复用」，业务数据全新建。
     *
     * <p>{@link #seed()} 与 {@link #reset()} 共用此逻辑，保证两者结果一致。
     */
    private void buildDemoData() {
        LocalDate today = LocalDate.now();

        // ---------- 1. 食材主数据（全局共享，天然幂等） ----------
        Map<String, Ingredient> ing = seedIngredients();

        // ---------- 2. 家庭：存在则复用（ID 不变 → token 继续有效） ----------
        Family family = familyRepository.findFirstByDemoTrue()
                .orElseGet(() -> familyRepository.save(
                        new Family(DEMO_FAMILY_NAME, DEMO_INVITE_CODE, true)));
        String familyId = family.getId();

        // ---------- 3. 成员（3 名：1 ADMIN + 2 MEMBER） ----------
        // 验收 1 要求「至少 3 个独立账号可加入同一家庭」；投票门槛要求 ≥2 人参与，
        // 3 名成员使 ceil(3/2)=2 的门槛在演示中可满足。
        // 注意：复用已有用户行，不删除不重建 —— 这是方案 A 的关键。
        User admin = ensureUser(DEMO_USERNAME, DEMO_EMAIL, "Demo Admin", familyId, Role.ADMIN);
        User member1 = ensureUser("demo_member1", "mia@menuloop.app", "Mia", familyId, Role.MEMBER);
        User member2 = ensureUser("demo_member2", "ken@menuloop.app", "Ken", familyId, Role.MEMBER);

        // ---------- 4. 饮食偏好：member1 花生过敏（用于验证硬性否决） ----------
        savePreferences(admin.getId(), Set.of("MILD"),
                Set.of(ing.get("egg").getId(), ing.get("tomato").getId()), Set.of(), Set.of());

        savePreferences(member1.getId(), Set.of("LESS_OIL"), Set.of(),
                // 硬性过滤输入：含花生的菜品必须被 D05/E04 强制排除
                Set.of(ing.get("peanut").getId()),
                Set.of(ing.get("coriander").getId()));

        savePreferences(member2.getId(), Set.of("SPICY"), Set.of(), Set.of(), Set.of());

        // ---------- 5. 菜品库（含 1 道含花生的菜，验证硬性否决） ----------
        Map<String, Recipe> recipes = seedRecipes(familyId, ing);

        // ---------- 6. 库存批次：3 临期 + 1 过期 + 若干正常 ----------
        seedBatches(familyId, ing, today);

        // ---------- 7. 历史菜单 + 历史评价（验收 8：第二轮体现第一轮） ----------
        seedHistory(familyId, recipes, admin, member1, member2, today);

        // ---------- 8. 进行中的投票周期（评委进入即可投票） ----------
        seedVotingCycle(familyId, recipes, admin, member1, member2, today);

        log.info("[Demo] 演示数据就绪：family={}, 邀请码={}, 账号={}/{}",
                familyId, DEMO_INVITE_CODE, DEMO_USERNAME, DEMO_PASSWORD);
    }

    /**
     * 清空演示家庭的<b>业务数据</b>（保留家庭与成员）。
     *
     * <p>删除顺序：先子表后父表，避免外键约束。
     */
    private void clearBusinessData(String familyId) {
        consumptionRepository.deleteByFamilyId(familyId);
        shoppingListRepository.deleteByFamilyId(familyId);

        // 采购项随 shopping_list 级联删除（orphanRemoval），此处无需单独处理
        mealRepository.deleteByFamilyId(familyId);
        menuRepository.deleteByFamilyId(familyId);

        // Vote 上没有 familyId 列（隔离靠 cycleId 传递），
        // 因此先取本家庭的周期 ID，再按 cycleId 删除。
        for (MenuCycle cycle : cycleRepository.findByFamilyIdOrderByCreatedAtDesc(familyId)) {
            voteRepository.deleteByCycleId(cycle.getId());
        }
        cycleRepository.deleteByFamilyId(familyId);

        batchRepository.deleteByFamilyId(familyId);
        feedbackRepository.deleteByFamilyId(familyId);
        tasteMemoryRepository.deleteByFamilyId(familyId);

        // 口味的集合字段（过敏/忌口等 ElementCollection）靠重写覆盖，
        // 见 savePreferences：已存在则更新内容，不删除行。
    }

    /**
     * 取用户，不存在则创建；已存在则校正其家庭归属与角色。
     *
     * <p><b>不删除、不重建</b>：ID 保持不变，这是 reset 后 token 仍有效的根本原因。
     */
    private User ensureUser(String username, String email, String nickname,
                            String familyId, Role role) {
        User user = userRepository.findByUsername(username)
                .orElseGet(() -> userRepository.save(
                        new User(username, passwordEncoder.encode(DEMO_PASSWORD), nickname)));

        user.setEmail(email);
        user.setNickname(nickname);
        user.setFamilyId(familyId);
        user.setRole(role);
        // 密码统一重置为演示密码，保证评委拿到的凭据始终有效
        user.setPasswordHash(passwordEncoder.encode(DEMO_PASSWORD));
        return userRepository.save(user);
    }

    /** 写入偏好：已存在则覆盖内容（清空后重填），保证 reset 后无残留。 */
    private void savePreferences(String memberId, Set<String> tasteTags,
                                 Set<String> favorites, Set<String> allergies,
                                 Set<String> avoids) {
        UserPreferences prefs = preferencesRepository.findByMemberId(memberId)
                .orElseGet(() -> new UserPreferences(memberId));
        // 先清空集合字段再填入：ElementCollection 的差异更新不做删除，
        // 直接 set 新集合会让旧元素残留。
        prefs.getTasteTags().clear();
        prefs.getTasteTags().addAll(tasteTags);
        prefs.getFavoriteIngredients().clear();
        prefs.getFavoriteIngredients().addAll(favorites);
        prefs.getAllergies().clear();
        prefs.getAllergies().addAll(allergies);
        prefs.getLongTermAvoids().clear();
        prefs.getLongTermAvoids().addAll(avoids);
        preferencesRepository.save(prefs);
    }

    // ==================================================================
    // 种子数据构建
    // ==================================================================

    /** 食材主数据。返回 name → entity 的映射，便于后续引用稳定 ID。 */
    private Map<String, Ingredient> seedIngredients() {
        Map<String, Ingredient> map = new LinkedHashMap<>();
        map.put("egg", saveIngredient("Egg", IngredientCategory.OTHER, Unit.PC));
        map.put("tomato", saveIngredient("Tomato", IngredientCategory.VEGETABLE, Unit.PC));
        map.put("peanut", saveIngredient("Peanut", IngredientCategory.OTHER, Unit.G));
        map.put("coriander", saveIngredient("Coriander", IngredientCategory.VEGETABLE, Unit.G));
        map.put("pork", saveIngredient("Pork", IngredientCategory.MEAT, Unit.G));
        map.put("chicken", saveIngredient("Chicken", IngredientCategory.MEAT, Unit.G));
        map.put("rice", saveIngredient("Rice", IngredientCategory.STAPLE, Unit.G));
        map.put("noodle", saveIngredient("Noodle", IngredientCategory.STAPLE, Unit.G));
        map.put("broccoli", saveIngredient("Broccoli", IngredientCategory.VEGETABLE, Unit.G));
        map.put("spinach", saveIngredient("Spinach", IngredientCategory.VEGETABLE, Unit.G));
        map.put("potato", saveIngredient("Potato", IngredientCategory.VEGETABLE, Unit.G));
        map.put("carrot", saveIngredient("Carrot", IngredientCategory.VEGETABLE, Unit.G));
        map.put("garlic", saveIngredient("Garlic", IngredientCategory.CONDIMENT, Unit.G));
        map.put("onion", saveIngredient("Onion", IngredientCategory.VEGETABLE, Unit.PC));
        map.put("milk", saveIngredient("Milk", IngredientCategory.DAIRY, Unit.ML));
        map.put("tofu", saveIngredient("Tofu", IngredientCategory.OTHER, Unit.G));
        return map;
    }

    private Ingredient saveIngredient(String name, IngredientCategory category, Unit unit) {
        return ingredientRepository.findByNormalizedName(Ingredient.normalize(name))
                .orElseGet(() -> ingredientRepository.save(new Ingredient(name, category, unit)));
    }

    /**
     * 菜品库：8 道菜，其中「Kung Pao Chicken」含花生，
     * 用于验证 {@code systemHard} 硬性排除生效（验收 4 / D05 / E04）。
     */
    private Map<String, Recipe> seedRecipes(String familyId, Map<String, Ingredient> ing) {
        Map<String, Recipe> map = new LinkedHashMap<>();

        map.put("tomatoEgg", saveRecipe(familyId, "Tomato Egg Stir-fry",
                "Classic home-style dish", Set.of("MILD"), 15,
                new Object[][]{
                        {ing.get("tomato"), "3", Unit.PC},
                        {ing.get("egg"), "4", Unit.PC}
                }));

        map.put("broccoliPork", saveRecipe(familyId, "Broccoli with Pork",
                "Quick stir-fry", Set.of("MILD"), 20,
                new Object[][]{
                        {ing.get("broccoli"), "300", Unit.G},
                        {ing.get("pork"), "250", Unit.G},
                        {ing.get("garlic"), "10", Unit.G}
                }));

        map.put("kungPao", saveRecipe(familyId, "Kung Pao Chicken",
                "Spicy chicken with peanuts", Set.of("SPICY"), 25,
                new Object[][]{
                        {ing.get("chicken"), "300", Unit.G},
                        {ing.get("peanut"), "80", Unit.G},
                        {ing.get("onion"), "1", Unit.PC}
                }));

        map.put("potatoBeef", saveRecipe(familyId, "Braised Potato and Carrot",
                "Comfort stew", Set.of("MILD"), 35,
                new Object[][]{
                        {ing.get("potato"), "400", Unit.G},
                        {ing.get("carrot"), "200", Unit.G},
                        {ing.get("pork"), "200", Unit.G}
                }));

        map.put("eggFriedRice", saveRecipe(familyId, "Egg Fried Rice",
                "Fast one-pan meal", Set.of("MILD"), 10,
                new Object[][]{
                        {ing.get("rice"), "300", Unit.G},
                        {ing.get("egg"), "2", Unit.PC},
                        {ing.get("carrot"), "100", Unit.G}
                }));

        map.put("spinachTofu", saveRecipe(familyId, "Spinach with Tofu",
                "Light and healthy", Set.of("LESS_OIL"), 12,
                new Object[][]{
                        {ing.get("spinach"), "250", Unit.G},
                        {ing.get("tofu"), "200", Unit.G}
                }));

        map.put("noodleSoup", saveRecipe(familyId, "Chicken Noodle Soup",
                "Warm noodle soup", Set.of("MILD"), 30,
                new Object[][]{
                        {ing.get("noodle"), "200", Unit.G},
                        {ing.get("chicken"), "200", Unit.G},
                        {ing.get("onion"), "1", Unit.PC}
                }));

        map.put("milkEggCustard", saveRecipe(familyId, "Milk Egg Custard",
                "Soft dessert", Set.of("MILD"), 18,
                new Object[][]{
                        {ing.get("milk"), "200", Unit.ML},
                        {ing.get("egg"), "2", Unit.PC}
                }));

        return map;
    }

    private Recipe saveRecipe(String familyId, String name, String description,
                              Set<String> tags, Integer cookingMinutes, Object[][] items) {
        // 预置菜谱（familyId = null）只建一次，重复启动不会重复插入
        for (Recipe existing : recipeRepository.findByPresetTrue()) {
            if (existing.getName().equals(name)) {
                return existing;
            }
        }
        Recipe recipe = new Recipe(null, name);
        recipe.setDescription(description);
        recipe.setTags(tags);
        recipe.setCookingMinutes(cookingMinutes);
        recipe.setPreset(true);
        for (Object[] item : items) {
            Ingredient ingredient = (Ingredient) item[0];
            recipe.addIngredient(new RecipeIngredient(recipe, ingredient.getId(),
                    new BigDecimal((String) item[1]), (Unit) item[2]));
        }
        return recipeRepository.save(recipe);
    }

    /**
     * 库存批次：4 类场景全覆盖。
     * <ul>
     *   <li>3 个 NEAR_EXPIRY（1~3 天内）→ 首页临期区 + 清仓看板非空</li>
     *   <li>1 个 EXPIRED（昨天）→ 验证「过期不进入推荐与抵扣」（断言 2）</li>
     *   <li>若干 NORMAL → 验证常规抵扣</li>
     * </ul>
     */
    private void seedBatches(String familyId, Map<String, Ingredient> ing, LocalDate today) {
        // --- 临期批次（3 个） ---
        saveBatch(familyId, ing.get("tomato"), "3", Unit.PC, today.plusDays(3), StorageLocation.FRIDGE);
        saveBatch(familyId, ing.get("egg"), "6", Unit.PC, today.plusDays(2), StorageLocation.FRIDGE);
        saveBatch(familyId, ing.get("milk"), "500", Unit.ML, today.plusDays(1), StorageLocation.FRIDGE);

        // --- 已过期批次（1 个）：直接写仓储绕过 API 的 40006 校验 ---
        saveBatch(familyId, ing.get("spinach"), "200", Unit.G, today.minusDays(1), StorageLocation.FRIDGE);

        // --- 正常批次 ---
        saveBatch(familyId, ing.get("rice"), "2000", Unit.G, today.plusDays(180), StorageLocation.ROOM_TEMP);
        saveBatch(familyId, ing.get("noodle"), "500", Unit.G, today.plusDays(120), StorageLocation.ROOM_TEMP);
        saveBatch(familyId, ing.get("pork"), "800", Unit.G, today.plusDays(20), StorageLocation.FREEZER);
        saveBatch(familyId, ing.get("chicken"), "600", Unit.G, today.plusDays(25), StorageLocation.FREEZER);
        saveBatch(familyId, ing.get("potato"), "1000", Unit.G, today.plusDays(30), StorageLocation.ROOM_TEMP);
        saveBatch(familyId, ing.get("carrot"), "500", Unit.G, today.plusDays(14), StorageLocation.FRIDGE);
        saveBatch(familyId, ing.get("garlic"), "100", Unit.G, today.plusDays(90), StorageLocation.ROOM_TEMP);
        saveBatch(familyId, ing.get("onion"), "4", Unit.PC, today.plusDays(21), StorageLocation.ROOM_TEMP);
        saveBatch(familyId, ing.get("tofu"), "300", Unit.G, today.plusDays(5), StorageLocation.FRIDGE);
        saveBatch(familyId, ing.get("broccoli"), "250", Unit.G, today.plusDays(4), StorageLocation.FRIDGE);
    }

    private Batch saveBatch(String familyId, Ingredient ingredient, String quantity, Unit unit,
                            LocalDate expiryDate, StorageLocation location) {
        Batch batch = new Batch(familyId, ingredient.getId(), new BigDecimal(quantity),
                unit, expiryDate, location, BatchSource.MANUAL);
        batch.setState(BatchState.ACTIVE);
        return batchRepository.save(batch);
    }

    /**
     * 历史菜单 + 历史评价。
     *
     * <p>关键：给「Broccoli with Pork」留一条 {@code NEVER + TIRED_OF_IT} 评价，
     * 使第二轮推荐能体现第一轮反馈（验收 8 / 断言 13）。
     * 同时创建对应的 {@link TasteMemory}（14 天临时吃腻），供 D04 口味匹配与 D06 记忆提示读取。
     */
    private void seedHistory(String familyId, Map<String, Recipe> recipes,
                             User admin, User member1, User member2, LocalDate today) {
        LocalDate pastDate = today.minusDays(3);

        Menu menu = menuRepository.save(new Menu(familyId, null, pastDate, MealType.DINNER));
        Recipe broccoli = recipes.get("broccoliPork");
        Recipe tomatoEgg = recipes.get("tomatoEgg");

        Meal meal1 = mealRepository.save(new Meal(menu, broccoli.getId(), 3));
        meal1.setStatus(com.menuloop.domain.enums.MealStatus.COMPLETED);
        meal1 = mealRepository.save(meal1);

        Meal meal2 = mealRepository.save(new Meal(menu, tomatoEgg.getId(), 3));
        meal2.setStatus(com.menuloop.domain.enums.MealStatus.COMPLETED);
        mealRepository.save(meal2);

        // member1 评价 broccoli「别再做了 / 吃腻了」
        feedbackRepository.save(new Feedback(familyId, meal1.getId(), broccoli.getId(),
                member1.getId(), Rating.NEVER, FeedbackReason.TIRED_OF_IT));

        // member2 评价 tomatoEgg「还想再吃」
        feedbackRepository.save(new Feedback(familyId, meal2.getId(), tomatoEgg.getId(),
                member2.getId(), Rating.LOVE, null));
        // admin 评价 tomatoEgg「可以」
        feedbackRepository.save(new Feedback(familyId, meal2.getId(), tomatoEgg.getId(),
                admin.getId(), Rating.OKAY, null));

        // 口味记忆：broccoli 对 member1 是 14 天临时吃腻 → 降权，14 天后自动恢复
        tasteMemoryRepository.save(TasteMemory.temporaryDislike(
                familyId, member1.getId(), broccoli.getId(),
                Rating.NEVER, FeedbackReason.TIRED_OF_IT.name(), today));
    }

    /**
     * 进行中的投票周期。
     *
     * <p>设计要点：
     * <ul>
     *   <li>状态 {@code VOTING}，截止时间在<b>未来</b> → 评委进入即可投票</li>
     *   <li>候选菜品<b>不含</b>含花生的 Kung Pao Chicken（D05 已在生成阶段过滤，
     *       这里模拟过滤后的结果；{@code 04} §7 的 {@code systemHard} 是第二道防线）</li>
     *   <li>已预置 member1、member2 的投票 → 门槛（≥2 人）已满足，
     *       三种共识等级都能在结果页看到</li>
     *   <li>演示管理员<b>尚未投票</b> → 首页 B03 显示「待投票」，评委可亲手投</li>
     * </ul>
     */
    private void seedVotingCycle(String familyId, Map<String, Recipe> recipes,
                                 User admin, User member1, User member2, LocalDate today) {
        Recipe r1 = recipes.get("tomatoEgg");
        Recipe r2 = recipes.get("potatoBeef");
        Recipe r3 = recipes.get("eggFriedRice");
        Recipe r4 = recipes.get("spinachTofu");

        MenuCycle cycle = new MenuCycle(familyId, today.plusDays(1), MealType.DINNER,
                OffsetDateTime.now().plusHours(6));
        cycle.setStatus(com.menuloop.domain.enums.CycleStatus.VOTING);

        Set<String> members = new LinkedHashSet<>();
        members.add(admin.getId());
        members.add(member1.getId());
        members.add(member2.getId());
        cycle.setMemberIds(members);

        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(r1.getId());
        candidates.add(r2.getId());
        candidates.add(r3.getId());
        candidates.add(r4.getId());
        cycle.setCandidateRecipeIds(candidates);

        cycle = cycleRepository.save(cycle);

        // 让该周期成为家庭的「当前周期」
        final String cycleId = cycle.getId();
        familyRepository.findFirstByDemoTrue().ifPresent(f -> {
            f.setCurrentCycleId(cycleId);
            familyRepository.save(f);
        });

        // --- 预置投票，使三种共识等级都可见 ---
        // r1 (Tomato Egg): WANT(2) + WANT(2) = 2.00 → HIGH_CONSENSUS
        voteRepository.save(new Vote(cycle.getId(), r1.getId(), member1.getId(),
                VoteChoice.WANT, VetoType.NONE, null));
        voteRepository.save(new Vote(cycle.getId(), r1.getId(), member2.getId(),
                VoteChoice.WANT, VetoType.NONE, null));

        // r2 (Potato): OKAY(1) + SOFT NO(-1) = 0.00 → NOT_RECOMMENDED
        voteRepository.save(new Vote(cycle.getId(), r2.getId(), member1.getId(),
                VoteChoice.OKAY, VetoType.NONE, null));
        voteRepository.save(new Vote(cycle.getId(), r2.getId(), member2.getId(),
                VoteChoice.NO, VetoType.SOFT, FeedbackReason.TIRED_OF_IT));

        // r3 (Egg Fried Rice): OKAY(1) + WANT(2) = 1.50 → HIGH_CONSENSUS（边界值演示）
        voteRepository.save(new Vote(cycle.getId(), r3.getId(), member1.getId(),
                VoteChoice.OKAY, VetoType.NONE, null));
        voteRepository.save(new Vote(cycle.getId(), r3.getId(), member2.getId(),
                VoteChoice.WANT, VetoType.NONE, null));

        // r4 (Spinach Tofu): NO(-1) + WANT(2) = 0.50 → DISPUTED
        voteRepository.save(new Vote(cycle.getId(), r4.getId(), member1.getId(),
                VoteChoice.NO, VetoType.NONE, null));
        voteRepository.save(new Vote(cycle.getId(), r4.getId(), member2.getId(),
                VoteChoice.WANT, VetoType.NONE, null));

        log.info("[Demo] 投票周期 {} 已创建，候选 {} 道，已有 2 人投票（门槛已满足）",
                cycle.getId(), cycle.getCandidateRecipeIds().size());
    }

    /** 演示账号是否存在（供 Controller 判断是否需要提示先初始化）。 */
    @Transactional(readOnly = true)
    public boolean demoFamilyExists() {
        return familyRepository.findFirstByDemoTrue().isPresent();
    }

    /** 取演示家庭，不存在则抛 40401（供需要 familyId 的演示接口使用）。 */
    @Transactional(readOnly = true)
    public Family requireDemoFamily() {
        return familyRepository.findFirstByDemoTrue()
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    /** 供测试与排障：返回演示成员列表（3 名）。 */
    @Transactional(readOnly = true)
    public List<User> demoMembers() {
        return familyRepository.findFirstByDemoTrue()
                .map(f -> userRepository.findByFamilyIdOrderByCreatedAtAsc(f.getId()))
                .orElseGet(ArrayList::new);
    }

    /** 距今天数（保留给报表用；集中日期换算便于统一口径）。 */
    static long daysUntil(LocalDate date, LocalDate today) {
        return ChronoUnit.DAYS.between(today, date);
    }
}
