package com.menuloop.recipe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * TheMealDB 线上菜谱代理（2026-12，Dish library "网上菜谱" 区）。
 *
 * <p><b>为什么代理而不是浏览器直连</b>（用户决策 2026-12）：
 * <ul>
 *   <li>与现有 AI 模块一致——外部能力统一从后端发出，降级语义集中；
 *   <li>TheMealDB 的正式密钥（如将来申请）只出现在后端配置，不进前端包；
 *   <li>离线/超时/解析失败在后端统一折叠为 {@code offline:true} 的空结果，
 *       前端只需隐藏在线区，不重复处理网络错误。</li>
 * </ul>
 *
 * <p>API：{@code https://www.themealdb.com/api/json/v1/{key}/search.php?s={query}}。
 * 测试密钥就是字面量 {@code 1}（官方文档口径），免费、无需注册。空 query 时走
 * {@code random.php} 不合适（Dish library 是搜索语义），因此空 query 直接返回空结果。
 *
 * <p><b>永不抛异常</b>：任何网络/解析/限流问题都降级为 {@code online=false} +
 * 空列表。Dish library 的本地区（做过的菜）不依赖此服务，必须照常渲染。
 */
@Service
public class OnlineRecipeService {

    private static final Logger log = LoggerFactory.getLogger(OnlineRecipeService.class);

    /** 最多转发多少道菜给前端：Dish library 在线区是预览列表，全量翻页在官网。 */
    private static final int MAX_RESULTS = 12;

    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String apiKey;
    private final String searchUrlTemplate;

    public OnlineRecipeService(
            @Value("${menuloop.online-recipes.api-key:1}") String apiKey,
            @Value("${menuloop.online-recipes.search-url:https://www.themealdb.com/api/json/v1/{key}/search.php?s={query}}")
            String searchUrlTemplate) {
        this.apiKey = apiKey;
        this.searchUrlTemplate = searchUrlTemplate;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 线上菜谱行：仅取周视图菜品卡/库列表需要的字段。 */
    public record OnlineRecipe(
            String externalId,
            String name,
            String imageUrl,
            String category,
            String area,
            String instructions,
            String youtubeUrl) {
    }

    /**
     * 搜索结果。{@code online=false} 表示外部源当前不可用（断网/超时/解析失败），
     * {@code items} 为空——前端据此隐藏在线区并提示，本地区不受影响。
     */
    public record OnlineSearchResult(boolean online, String source, List<OnlineRecipe> items) {
    }

    /**
     * 按名称搜索 TheMealDB。空/空白 query 返回在线但空结果（不算故障）。
     */
    public OnlineSearchResult search(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            return new OnlineSearchResult(true, "TheMealDB", List.of());
        }

        String url = searchUrlTemplate
                .replace("{key}", apiKey == null || apiKey.isBlank() ? "1" : apiKey)
                .replace("{query}", urlEncode(query));

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("[OnlineRecipes] TheMealDB 返回非 200：{}（query={}）", response.statusCode(), query);
                return new OnlineSearchResult(false, "TheMealDB", List.of());
            }

            JsonNode meals = mapper.readTree(response.body()).path("meals");
            // TheMealDB 查不到时返回 {"meals": null}，不是空数组。
            if (meals.isNull() || !meals.isArray() || meals.isEmpty()) {
                return new OnlineSearchResult(true, "TheMealDB", List.of());
            }

            List<OnlineRecipe> items = new ArrayList<>();
            for (JsonNode meal : meals) {
                if (items.size() >= MAX_RESULTS) {
                    break;
                }
                items.add(toRecipe(meal));
            }
            return new OnlineSearchResult(true, "TheMealDB", items);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new OnlineSearchResult(false, "TheMealDB", List.of());
        } catch (Exception ex) {
            // 断网/DNS 失败/超时/JSON 损坏：统一降级，不打断本地区渲染。
            log.warn("[OnlineRecipes] TheMealDB 请求失败（query={}）：{}", query, ex.getMessage());
            return new OnlineSearchResult(false, "TheMealDB", List.of());
        }
    }

    private static OnlineRecipe toRecipe(JsonNode meal) {
        return new OnlineRecipe(
                meal.path("idMeal").asText(null),
                meal.path("strMeal").asText(null),
                meal.path("strMealThumb").asText(null),
                meal.path("strCategory").asText(null),
                meal.path("strArea").asText(null),
                meal.path("strInstructions").asText(null),
                meal.path("strYoutube").asText(null));
    }

    private static String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }
}
