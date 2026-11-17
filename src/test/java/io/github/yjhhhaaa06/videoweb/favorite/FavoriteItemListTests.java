package io.github.yjhhhaaa06.videoweb.favorite;

import io.github.yjhhhaaa06.videoweb.support.AbstractHttpIntegrationTest;
import io.github.yjhhhaaa06.videoweb.support.Envelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 收藏一期 <b>T6：夹内列表分页（含失效占位）</b> 的契约测试（{@code 能力 一期-7}，R-03 / R-07 / G12）。
 *
 * <h2>覆盖什么（期望值全部出自业务口径，盖住实现照样写得出来）</h2>
 * <ul>
 *   <li><b>顺序</b>：收藏时间倒序（favorite-需求.md §三）—— 最近收藏的排最前；同秒并用 {@code id} 兜底；</li>
 *   <li>★ <b>分页单位是收藏记录行</b>（G12）：{@code total} <b>含</b>失效条目（R-07），
 *       页与页之间**不重不漏**（并集 = 全量、交集 = 空）；</li>
 *   <li>★ <b>失效条目脱敏</b>（R-03）：{@code invalid=true}、标题是「内容已失效」、
 *       {@code coverUrl} / {@code authorName} / {@code authorId} 恒为 {@code null} ——
 *       <b>不含原标题 / 封面 / 作者</b>；且失效条目**保留 {@code contentId}**（移出要它）；</li>
 *   <li>★ <b>"装不出来"也占位</b>（R-11）：视频行缺失 / 未知 type 的 {@code is_deleted = 0}
 *       内容 ⇒ 同样 {@code invalid=true} + 占位（口径"**看不了 ≈ 失效**"）；</li>
 *   <li>★ <b>一整页都是失效条目也返回满页</b>（G12）：跳过 ⇒ 用户看不到 ⇒ 也就永远清不掉；</li>
 *   <li>★ <b>失效条目能移出</b>（与 T4 联动，R-07）：占位能看见 ⇒ 就该删得掉；</li>
 *   <li>归属与鉴权：他人的夹 403 / 不存在的夹 404 / 缺 {@code folderId} 400 / 未登录 401；</li>
 *   <li>形状契约：信封 5 键、条目 7 键（多一个 = 把别处信息带出来；少一个 = 破坏渲染或移出）；</li>
 *   <li>分页归一：{@code page} 非数字 → 1、{@code pageSize} 非数字 → 100、超大 → 上限 100。</li>
 * </ul>
 *
 * <h2>★ 期望值怎么来的（规避"迎合型伪测试"）</h2>
 * "倒序"出自favorite-需求.md §三「按收藏时间倒序」；"total 含失效"出自 R-07（B 站实测：失效视频算进
 * 收藏夹视频数）；"脱敏"出自 R-03（只给占位，**不返回原标题 / 封面 / 作者**）；
 * ★ "装不出来也占位"出自 R-11（**"看不了 ≈ 失效"**：不存在 / 已删下架 / 媒体损坏 / 未知类型
 * 统一折叠为占位，2026-10-09 拍板）；
 * "整页失效也满页"出自 G12 与 R-07 的"可移出"理由（看不见就清不掉）；
 * "失效能移出"出自 G11（{@code remove} 不校验内容存在性）；
 * 归属与鉴权口径出自 {@code FavoriteService} 类注释的表与 T2~T5 一贯形态。
 * 盖住实现，这些断言照样写得出来。
 *
 * <h2>★ 反向验证（逐条注入 → 确认变红 → 还原；实测记录见 T6 回写，T8 收口复核）</h2>
 * <ul>
 *   <li>去掉 {@code FavoriteService.toItemVO} 的失效分支（{@code content == null} 也当正常行）
 *       ⇒ 脱敏与"装不出来也占位"用例变红（占位字段全成 null）；</li>
 *   <li>★ 把"取不到"当有效（不渲染占位）⇒ {@code 装不出来也占位} 必须变红 ——
 *       这是 R-11 口径的**唯一钉子**（旧实现"JOIN content + is_deleted"在此注入下不会红：
 *       它本来就测不出"视频行缺失 / 未知 type"）；</li>
 *   <li>{@code ORDER BY} 的 {@code i.create_time DESC} 换成 {@code i.id DESC} ⇒ 倒序与分页用例变红；</li>
 *   <li>★ <b>2026-11-15 起"我的"夹内分页换了两条 SQL</b>（归属 + total 合并成
 *       {@code FavoriteFolderDao#findOwnerAndItemCount}），**对位注入点随之改变**：
 *       <ul>
 *         <li>{@code LEFT JOIN} 改 {@code JOIN} ⇒ {@code 空夹返回空页而非404}（200→404）与
 *             {@code 归属与参数错误线}（他人的**空**夹 403→404）一起变红（实测 2 红）；</li>
 *         <li>注释掉 {@code FavoriteService#listFolderItems} 的 {@code requireOwnerId}
 *             ⇒ {@code 归属与参数错误线} 与 {@code 他人非空夹仍然403} 一起变红（403→200，实测 2 红）；</li>
 *         <li>{@code COUNT(i.id)} 写成 {@code COUNT(*)} ⇒ 空夹被算成 1 条 ⇒ 空夹用例变红；</li>
 *         <li>去掉 {@code WHERE f.id = #{id}} ⇒ 多行 ⇒ {@code TooManyResultsException} ⇒ 500。</li>
 *       </ul></li>
 *   <li>去掉 {@code findPageByFolderId} 的 {@code folder_id = ?} 条件 ⇒ {@code total包含失效条目}
 *       变红（total 4→6、list 4→6）。⚠️ 判别力来自该用例的"**干扰夹**"对照 —— T8 只读审查
 *       发现原夹具全为单夹，去掉 {@code folder_id} 过滤**可能仍绿**，故已把对照固化进夹具。</li>
 *   <li>去掉 {@code /api/v1/favorites} 的 {@code @RequiresLogin} ⇒ {@code SecurityContractTests} 变红
 *       （而本类 HTTP 用例**全绿** —— 又一次证实 T2 教训：HTTP 侧的 401 由 {@code @CurrentUserId}
 *       的参数解析器兜出，对 {@code @RequiresLogin} 机制是**假绿**）。</li>
 * </ul>
 * ⚠️ <b>对 {@code countByFolderId} 的注入已不再是本端点的判别点</b>（2026-11-15 起它只服务
 * 容量判定与"他人公开"路径）：给它加 {@code JOIN content}、或去掉它的 {@code folder_id}，本类
 * **不产生**红点 —— 别据此判断测试有没有判别力（注入点已随实现迁移）。
 * ⚠️ 已随 T6 残留提交（2026-10-09）作废的旧注入点（机制已不在本域）："SQL 的 invalid 恒 0"、
 * "c.is_deleted 写成 = 1" —— 两者针对旧的"自持 SQL 判失效"，新机制下对位物是上面两条
 * （content 装载契约折叠 + 本域占位组装）。★ "LEFT JOIN 改 INNER JOIN" **不再作废**，
 * 但它现在打的是 {@code findOwnerAndItemCount}，不是旧 SQL 的失效判定。
 *
 * <h2>★ 一次实测到的假绿，已修（T6-2b）</h2>
 * 首轮注入"把排序键换成 {@code i.id DESC}"得到 **0 红** —— 夹具按"先插最早收的、后插最近收的"
 * 造数据，于是 {@code favorite_item.id} 序与收藏时间序**同向**，实现改成按 id 排也照样绿。
 * ★ 教训（可迁移）：**断言"顺序"的用例，必须让排序键序与 id 序反向** ——
 * 夹具的插入顺序本身就是判别力的一部分，不是中性的实现细节。
 * 修法：本类"倒序"用例**倒着插**（最近收的拿最小 id）、"分页"用例从新到旧插，两处互为对照。
 *
 * <p>同秒 tie-breaker 那条**实测有判别力**（去掉 {@code , i.id DESC} ⇒ 1 红）：
 * MySQL 在 {@code create_time} 并列时按索引序回行，恰好与 {@code id DESC} 相反。
 * ⚠️ 但这是"实测成立"而非"规范保证" —— 若将来执行计划变了（如换索引），
 * 该条可能退化成只钉契约；复核时**重新注入**即可，别把它当成永久判别力。
 *
 * <h2>独立性</h2>
 * 关键计数一律用**独立 oracle** 直查 {@code favorite_item} 复算（{@code COUNT(*)}），不信接口回显；
 * 时间窗用 **DB 时钟**（{@code NOW() - INTERVAL n DAY}）造，不绑 JVM 时间（容器是 UTC）。
 */
class FavoriteItemListTests extends AbstractHttpIntegrationTest {

    private static final String PASSWORD = "abc123456";

    /** 失效占位标题（R-03；与 {@code FavoriteService.INVALID_CONTENT_TITLE} 同源，此处独立写死以免抄实现）。 */
    private static final String INVALID_TITLE = "内容已失效";

    /** 刻意**不**在 content 表插行的"幽灵内容 id"（内容行真没了，R-07 失效形态之一）。 */
    private static final long GHOST_CONTENT_ID = 990601L;

    @BeforeEach
    void 清空本域相关表() {
        // 在基类的 DELETE FROM users 之后执行（JUnit5 父类 @BeforeEach 先跑）。
        jdbcTemplate.update("DELETE FROM content_media");
        jdbcTemplate.update("DELETE FROM favorite_item");
        jdbcTemplate.update("DELETE FROM favorite_folder");
        jdbcTemplate.update("DELETE FROM content");
    }

    // ========================================================================
    // 1. 空态
    // ========================================================================

    @Test
    @DisplayName("空夹：list=[]、total=0、totalPages=0（**不 404**）；信封是分页形状")
    void 空夹返回空页而非404() {
        TestUser me = register("13800004001", "空夹用户");
        long folder = insertFolder(me.id, "空夹");

        ResponseEntity<String> resp = list(me.token, folder, null, null);
        assertThat(resp.getStatusCode().value()).as("空夹是合法状态（R-01 懒建同款口径）").isEqualTo(200);
        JsonNode data = Envelope.data(resp);
        assertThat(data.path("list").isArray()).as("★ 空态是**空数组**，不是 null / 不是缺键").isTrue();
        assertThat(data.path("list").size()).isZero();
        assertThat(data.path("total").asLong()).isZero();
        assertThat(data.path("page").asLong()).isEqualTo(1L);
        assertThat(data.path("pageSize").asLong()).as("缺省信封 = 100").isEqualTo(100L);
        assertThat(data.path("totalPages").asLong()).as("total=0 ⇒ 0 页").isZero();
        assertThat(oracleItemCount(folder)).isZero();
    }

    // ========================================================================
    // 2. ★ 顺序（收藏时间倒序）
    // ========================================================================

    @Test
    @DisplayName("★收藏时间倒序：最近收藏的排最前；favoriteTime 逐条严格递减")
    void 按收藏时间倒序() {
        TestUser me = register("13800004002", "顺序用户");
        long folder = insertFolder(me.id, "顺序夹");
        long oldest = insertContent(me.id, "最早收的", 0);
        long middle = insertContent(me.id, "中间收的", 0);
        long newest = insertContent(me.id, "最近收的", 0);
        // ★ 刻意**倒着**插收藏记录：让"最近收的"拿到**最小**的 favorite_item.id。
        //   否则 id 序与收藏时序同向 ⇒ 实现改成 `ORDER BY i.id DESC` 也照样绿 ——
        //   本用例就分不出"按收藏时间排"和"按 id 排"（T6 反向验证注入⑤实测到的假绿，已修）。
        insertItem(folder, me.id, newest, 1);
        insertItem(folder, me.id, middle, 2);
        insertItem(folder, me.id, oldest, 3);

        JsonNode data = Envelope.data(list(me.token, folder, null, null));
        assertThat(data.path("total").asLong()).isEqualTo(3L);
        assertThat(contentIds(data.path("list")))
                .as("★ 倒序：最近收藏（1 天前）排最前（favorite-需求.md §三）")
                .containsExactly(newest, middle, oldest);
        assertThat(titles(data.path("list"))).containsExactly("最近收的", "中间收的", "最早收的");

        List<String> times = favoriteTimes(data.path("list"));
        assertThat(times).hasSize(3);
        for (int i = 1; i < times.size(); i++) {
            assertThat(times.get(i - 1).compareTo(times.get(i)))
                    .as("favoriteTime 必须严格递减（第 %d 条 vs 第 %d 条）", i, i + 1)
                    .isPositive();
        }
    }

    @Test
    @DisplayName("同秒收藏的 tie-breaker：create_time 并列时按 id DESC（否则页间顺序不确定 ⇒ 分页重漏）")
    void 同秒收藏按id倒序() {
        TestUser me = register("13800004003", "同秒用户");
        long folder = insertFolder(me.id, "同秒夹");
        long first = insertContent(me.id, "先收的", 0);
        long second = insertContent(me.id, "后收的", 0);
        // 两条钉到同一个 datetime（秒精度 ⇒ 必然并列）
        insertItemAt(folder, me.id, first, "2026-10-01 00:00:00");
        insertItemAt(folder, me.id, second, "2026-10-01 00:00:00");

        assertThat(contentIds(Envelope.data(list(me.token, folder, null, null)).path("list")))
                .as("同秒 ⇒ 后插入（id 更大）的在前，与 'id DESC' tie-breaker 一致")
                .containsExactly(second, first);
    }

    // ========================================================================
    // 3. ★ 分页边界（不重不漏）
    // ========================================================================

    @Test
    @DisplayName("★分页不重不漏：5 条分 pageSize=2 三页，逐页顺序正确、并集=全量、交集为空")
    void 分页不重不漏() {
        TestUser me = register("13800004004", "分页用户");
        long folder = insertFolder(me.id, "分页夹");
        // ★ 从**新到旧**插（i 天前，i 越小越新）：于是 favorite_item.id 也是"新→旧"递增，
        //   id 序与收藏时序**同向**。这样才与下一条用例形成对照 ——
        //   见"倒序"用例里倒着插的那条注释（两处合起来才能分出"按时间排"与"按 id 排"）。
        List<Long> expectedNewestFirst = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            long content = insertContent(me.id, "内容" + i, 0);
            insertItem(folder, me.id, content, i);
            expectedNewestFirst.add(content);
        }
        assertThat(oracleItemCount(folder)).isEqualTo(5L);

        JsonNode page1 = Envelope.data(list(me.token, folder, "1", "2"));
        assertThat(page1.path("total").asLong()).as("total 与 oracle 一致（5 条记录）").isEqualTo(5L);
        assertThat(page1.path("totalPages").asLong()).as("ceil(5/2)=3").isEqualTo(3L);
        List<Long> p1 = contentIds(page1.path("list"));
        List<Long> p2 = contentIds(Envelope.data(list(me.token, folder, "2", "2")).path("list"));
        List<Long> p3 = contentIds(Envelope.data(list(me.token, folder, "3", "2")).path("list"));

        assertThat(p1).as("第 1 页 = 最新两条").isEqualTo(expectedNewestFirst.subList(0, 2));
        assertThat(p2).isEqualTo(expectedNewestFirst.subList(2, 4));
        assertThat(p3).as("第 3 页只剩 1 条（不补位）").isEqualTo(expectedNewestFirst.subList(4, 5));

        List<Long> union = new ArrayList<>(p1);
        union.addAll(p2);
        union.addAll(p3);
        assertThat(union).as("★ 并集 = 全量且**无重复**（不重不漏）")
                .containsExactlyElementsOf(expectedNewestFirst);
    }

    @Test
    @DisplayName("分页归一：page=0/abc → 1；pageSize=0/abc → 100；pageSize=999 → 上限 100；pageSize=3 → 回显 3")
    void 分页参数归一() {
        TestUser me = register("13800004005", "归一用户");
        long folder = insertFolder(me.id, "归一夹");
        for (int i = 3; i >= 1; i--) {
            insertItem(folder, me.id, insertContent(me.id, "内容" + i, 0), i);
        }

        assertThat(Envelope.data(list(me.token, folder, "0", null)).path("page").asLong())
                .as("page ≤ 0 → 1").isEqualTo(1L);
        assertThat(Envelope.data(list(me.token, folder, "abc", null)).path("page").asLong())
                .as("page 非数字 → 1（与全项目分页端点同款静默归一）").isEqualTo(1L);
        assertThat(Envelope.data(list(me.token, folder, null, "abc")).path("pageSize").asLong())
                .as("pageSize 非数字 → 缺省 100").isEqualTo(100L);
        assertThat(Envelope.data(list(me.token, folder, null, "999")).path("pageSize").asLong())
                .as("超上限 → 100（域级上限）").isEqualTo(100L);
        assertThat(Envelope.data(list(me.token, folder, null, "2")).path("pageSize").asLong())
                .as("小信封原样回显（否则没法用小信封跨页验证）").isEqualTo(2L);
        assertThat(Envelope.data(list(me.token, folder, null, "2")).path("list").size())
                .as("pageSize=2 ⇒ 第 1 页 2 条").isEqualTo(2);
    }

    // ========================================================================
    // 4. ★ 失效条目：脱敏 + 计入 + 满页 + 能移出
    // ========================================================================

    @Test
    @DisplayName("分页边界：越过末尾 ⇒ 200 + 空页 + total 不变；page 极大**不得 500**（offset 用 long 防溢出）")
    void 分页越界与极大页码() {
        TestUser me = register("13800004014", "越界用户");
        long folder = insertFolder(me.id, "越界夹");
        for (int i = 3; i >= 1; i--) {
            insertItem(folder, me.id, insertContent(me.id, "内容" + i, 0), i);
        }

        JsonNode beyond = Envelope.data(list(me.token, folder, "99", "2"));
        assertThat(beyond.path("list").size()).as("越过末尾 ⇒ 空页（不是 404、不是报错）").isZero();
        assertThat(beyond.path("total").asLong()).as("total 仍报全量（3）").isEqualTo(3L);

        ResponseEntity<String> huge = list(me.token, folder, "2147483647", "100");
        assertThat(huge.getStatusCode().value())
                .as("★ page 极大不得 500 —— offset 用 int 会溢出成负数 ⇒ `OFFSET -…` 是 SQL 语法错"
                        + "（FeedService / CommentService 已用 long，本路径同口径）")
                .isEqualTo(200);
        assertThat(Envelope.data(huge).path("list").size()).isZero();
    }

    @Test
    @DisplayName("★失效条目脱敏：invalid=true、标题=「内容已失效」、**不含原标题/封面/作者**；正常条目三者齐全")
    void 失效条目脱敏不含原标题封面作者() {
        TestUser me = register("13800004006", "脱敏用户");
        long folder = insertFolder(me.id, "含失效的夹");
        long alive = insertContent(me.id, "正常内容的标题", 0);
        long softDeleted = insertContent(me.id, "作者已删的标题", 1);   // is_deleted = 1
        insertItem(folder, me.id, alive, 2);
        insertItem(folder, me.id, softDeleted, 1);
        insertItem(folder, me.id, GHOST_CONTENT_ID, 0);                 // 内容行真没了

        JsonNode data = Envelope.data(list(me.token, folder, null, null));
        assertThat(data.path("total").asLong()).as("三条记录都在（含失效）").isEqualTo(3L);

        JsonNode valid = requireItem(data.path("list"), alive);
        assertThat(valid.path("invalid").asBoolean())
                .as("★ 正向断 false —— 缺失键时 asBoolean() 恒 false，只有 true/false 成对才能证明键名")
                .isFalse();
        assertThat(valid.path("title").asString()).isEqualTo("正常内容的标题");
        assertThat(valid.path("coverUrl").asString())
                .as("★ 钉住封面 URL 的**整个值**：只断「非空白」是假绿（T6-4 实测过前缀拼错无人察觉）。"
                        + " ⚠️ 一期 video.media.base-url 默认空串 ⇒ content 域的 jointUrl 是恒等变换，"
                        + " 故期望值就是夹具写入的相对路径；若将来给测试环境配了该前缀，"
                        + " 本断言须改成「以 baseUrl 开头 + 以该相对路径结尾」")
                .isEqualTo("/upload/cover/" + alive + ".png");
        assertThat(valid.path("authorName").asString())
                .as("★ 正常条目**有**作者（同理，否则'失效无作者'恒 null ⇒ 假绿）").isEqualTo("脱敏用户");
        assertThat(valid.path("authorId").asLong())
                .as("★ R-38：正常条目带作者 id（前端据此跳 /space/{id}）").isEqualTo(me.id);

        for (long invalidContent : new long[]{softDeleted, GHOST_CONTENT_ID}) {
            JsonNode item = requireItem(data.path("list"), invalidContent);
            assertThat(item.path("invalid").asBoolean())
                    .as("失效（is_deleted=%d / 行没了）⇒ invalid=true", invalidContent == softDeleted ? 1 : -1)
                    .isTrue();
            assertThat(item.path("title").asString()).as("标题位写「内容已失效」").isEqualTo(INVALID_TITLE);
            assertThat(item.path("title").asString())
                    .as("★ 不得是原标题（R-03：删了就不该再被检索到）").isNotEqualTo("作者已删的标题");
            assertThat(item.path("coverUrl").isNull())
                    .as("★ 封面为 null —— isNull() 区分'键存在且为 null'与'键缺失'").isTrue();
            assertThat(item.path("authorName").isNull()).as("★ 作者为 null").isTrue();
            assertThat(item.path("authorId").isNull())
                    .as("★ R-38：失效条目**连作者 id 也不能给**（只清名字不清 id 仍能拼出空间链接）").isTrue();
            assertThat(item.path("contentId").asLong())
                    .as("★ 保留 contentId（移出要它：失效条目必须删得掉）").isEqualTo(invalidContent);
            assertThat(item.path("favoriteTime").asString())
                    .as("收藏时间仍是事实，照常返回（断 isNotBlank 而非「键不缺失」—— 空串也能通过后者）")
                    .isNotBlank();
        }
    }

    @Test
    @DisplayName("★装载不出来的内容也占位（R-11 看不了≈失效）：视频行缺失 / 未知 type ⇒ invalid=true、不带原标题封面作者")
    void 装载不出来的内容也占位() {
        TestUser me = register("13800004015", "损坏态用户");
        long folder = insertFolder(me.id, "损坏态夹");
        long missingVideo = insertUnbuildableContent(me.id, "视频行缺失的标题");
        long unknownType = insertUnknownTypeContent(me.id, "未知类型的标题");
        insertItem(folder, me.id, missingVideo, 2);
        insertItem(folder, me.id, unknownType, 1);

        JsonNode data = Envelope.data(list(me.token, folder, null, null));
        assertThat(data.path("total").asLong())
                .as("两条记录都在（装不装得出来不改计数，G12）").isEqualTo(2L);

        for (JsonNode item : data.path("list")) {
            assertThat(item.path("invalid").asBoolean())
                    .as("★ R-11：is_deleted = 0 但装不出来 ⇒ 照样占位"
                            + "（旧'JOIN content 判 is_deleted'的实现下本断言必绿 ⇒ 它是新口径的钉子）")
                    .isTrue();
            assertThat(item.path("title").asString())
                    .as("标题位写「内容已失效」（装不出来 = 看不了 = 失效）").isEqualTo(INVALID_TITLE);
            assertThat(item.path("title").asString())
                    .as("占位不是打标：不得带原标题")
                    .isNotEqualTo("视频行缺失的标题").isNotEqualTo("未知类型的标题");
            assertThat(item.path("coverUrl").isNull())
                    .as("封面为 null（占位卡片不给素材）").isTrue();
            assertThat(item.path("authorName").isNull()).as("作者为 null").isTrue();
            assertThat(item.path("authorId").isNull()).as("R-38：装不出来的条目同样不给作者 id").isTrue();
        }
        assertThat(contentIds(data.path("list")))
                .as("★ 保留 contentId（移出要它：占位条目必须删得掉）")
                .containsExactly(unknownType, missingVideo);
        assertThat(oracleItemCount(folder)).as("独立 oracle：2 条收藏记录").isEqualTo(2L);
    }

    @Test
    @DisplayName("★total 含失效条目：2 正常 + 2 失效 ⇒ total=4（与独立 oracle 的 COUNT(*) 一致）")
    void total包含失效条目() {
        TestUser me = register("13800004007", "计数用户");
        long folder = insertFolder(me.id, "混杂夹");
        long normal1 = insertContent(me.id, "正常1", 0);
        long normal2 = insertContent(me.id, "正常2", 0);
        long deleted = insertContent(me.id, "作者删除", 1);   // is_deleted = 1
        long hidden = insertContent(me.id, "管理员下架", 2);  // is_deleted = 2
        insertItem(folder, me.id, normal1, 4);
        insertItem(folder, me.id, normal2, 3);
        insertItem(folder, me.id, deleted, 2);
        insertItem(folder, me.id, hidden, 1);

        // ★ 干扰夹：**另一个夹**里的记录不得混进本夹的 total / 列表 —— 缺这个对照，
        //   去掉 countByFolderId / findPageByFolderId 的 `folder_id = ?` 条件仍绿（T8 F3）。
        long noiseFolder = insertFolder(me.id, "干扰夹");
        insertItem(noiseFolder, me.id, insertContent(me.id, "干扰内容1", 0), 2);
        insertItem(noiseFolder, me.id, insertContent(me.id, "干扰内容2", 0), 1);

        JsonNode data = Envelope.data(list(me.token, folder, null, null));
        assertThat(oracleItemCount(folder)).as("独立 oracle：4 条收藏记录").isEqualTo(4L);
        assertThat(oracleItemCount(noiseFolder)).as("对照：干扰夹另有 2 条").isEqualTo(2L);
        assertThat(data.path("total").asLong())
                .as("★ total 必须等于收藏**记录**数（含失效）—— 与 /folder/list 的 itemCount 同一口径")
                .isEqualTo(oracleItemCount(folder));
        assertThat(data.path("list").size()).as("一页装得下 4 条 ⇒ 满页返回（不跳过失效）").isEqualTo(4);

        // ★ 跨端点同口径（2026-11-15）：本端点的 total 与夹列表的 itemCount 现在来自**两条不同
        //   SQL**（findOwnerAndItemCount vs findByUserIdWithItemCount）—— "同一个数"只能靠断言钉住，
        //   否则"夹上写 4 条、进去只有 3 条"这类漂移没有任何用例能发现。
        JsonNode folders = Envelope.data(get("/api/v1/favorite-folders", me.token));
        assertThat(folderItemCount(folders, folder))
                .as("★ total ↔ /favorite-folders 的 itemCount 必须逐值相等（含失效条目）")
                .isEqualTo(data.path("total").asLong());
        assertThat(folderItemCount(folders, noiseFolder))
                .as("对照：干扰夹的 itemCount 各算各的（两夹不得混算）")
                .isEqualTo(2L);

        // ⚠️ 按 contentId 定位而不是按下标 —— 列表是**收藏时间倒序**，下标与插入序无关
        //   （本例下标 0 恰恰是最晚收藏的"管理员下架"那条）。
        assertThat(requireItem(data.path("list"), deleted).path("invalid").asBoolean())
                .as("is_deleted=1（作者删除）⇒ 失效").isTrue();
        assertThat(requireItem(data.path("list"), hidden).path("invalid").asBoolean())
                .as("★ is_deleted=2（管理员下架）也算失效 ⇒ 判据必须覆盖三态，别写成 = 1").isTrue();
        assertThat(requireItem(data.path("list"), normal1).path("invalid").asBoolean()).isFalse();
        assertThat(requireItem(data.path("list"), normal2).path("invalid").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("★一整页都是失效条目也返回满页（G12）：3 条全失效、pageSize=2 ⇒ 第 1 页仍 2 条")
    void 整页失效也返回满页() {
        TestUser me = register("13800004008", "全失效用户");
        long folder = insertFolder(me.id, "全失效夹");
        insertItem(folder, me.id, GHOST_CONTENT_ID, 3);
        insertItem(folder, me.id, GHOST_CONTENT_ID + 1, 2);
        insertItem(folder, me.id, insertContent(me.id, "被下架的", 2), 1);

        JsonNode data = Envelope.data(list(me.token, folder, "1", "2"));
        assertThat(data.path("total").asLong()).isEqualTo(3L);
        assertThat(data.path("list").size())
                .as("★ 跳过 ⇒ 用户看不到 ⇒ 也就永远清不掉（R-07 的'可移出'落空）").isEqualTo(2);
        for (JsonNode item : data.path("list")) {
            assertThat(item.path("invalid").asBoolean()).isTrue();
            assertThat(item.path("title").asString()).isEqualTo(INVALID_TITLE);
        }
    }

    @Test
    @DisplayName("★失效条目能移出（与 T4 联动）：占位删掉后从列表消失、total-1（G11）")
    void 失效条目能移出() {
        TestUser me = register("13800004009", "清理占位用户");
        long folder = insertFolder(me.id, "待清理夹");
        long alive = insertContent(me.id, "正常的", 0);
        long softDeleted = insertContent(me.id, "已删的", 1);
        insertItem(folder, me.id, alive, 2);
        insertItem(folder, me.id, softDeleted, 1);

        JsonNode before = Envelope.data(list(me.token, folder, null, null));
        assertThat(before.path("total").asLong()).isEqualTo(2L);
        assertThat(itemByContentId(before.path("list"), softDeleted)).isNotNull();

        // /api/v1/favorites 刻意**不校验内容存在性**（G11）⇒ 失效条目必须删得掉
        ResponseEntity<String> removed = remove(me.token, folder, softDeleted);
        assertThat(removed.getStatusCode().value())
                .as("失效条目移出 ⇒ 204（不是 404；`T59`：删除无体）").isEqualTo(204);

        JsonNode after = Envelope.data(list(me.token, folder, null, null));
        assertThat(after.path("total").asLong()).as("total 减 1").isEqualTo(1L);
        assertThat(oracleItemCount(folder)).as("独立 oracle：DB 里只剩 1 条").isEqualTo(1L);
        assertThat(contentIds(after.path("list"))).containsExactly(alive);
        assertThat(itemByContentId(after.path("list"), softDeleted)).as("占位已从列表消失").isNull();
    }

    // ========================================================================
    // 5. 归属 / 鉴权 / 参数
    // ========================================================================

    @Test
    @DisplayName("归属与参数：他人的夹 403、不存在的夹 404、缺 folderId 400（缺参由 Spring 参数绑定拦）")
    void 归属与参数错误线() {
        TestUser me = register("13800004010", "甲");
        TestUser other = register("13800004011", "乙");
        long mine = insertFolder(me.id, "甲的夹");
        long theirs = insertFolder(other.id, "乙的夹");
        insertItem(mine, me.id, insertContent(me.id, "甲的内容", 0), 1);

        ResponseEntity<String> theirsResp = list(me.token, theirs, null, null);
        assertThat(theirsResp.getStatusCode().value())
                .as("别人的夹 ⇒ 403（与改名/删除/移出同一口径）").isEqualTo(403);
        // ★ 403 的**文案**也是判据：2026-11-15 把归属判定抽成 requireOwnerId（本类内单点），
        //   若两处各写一句，会慢慢漂开而没人发现。用写路径的同一条拒绝做对照（DELETE 先判归属，
        //   不会真的删掉别人的夹）。
        ResponseEntity<String> theirsDelete = delete("/api/v1/favorite-folders/" + theirs, me.token);
        assertThat(theirsDelete.getStatusCode().value()).isEqualTo(403);
        assertThat(Envelope.msg(theirsResp))
                .as("403 文案必须与写路径逐字相同（判据与文案只留一处）")
                .isNotBlank()
                .isEqualTo(Envelope.msg(theirsDelete));
        assertThat(list(me.token, 999999999L, null, null).getStatusCode().value())
                .as("不存在的夹 ⇒ 404").isEqualTo(404);
        assertThat(get("/api/v1/favorites", me.token).getStatusCode().value())
                .as("缺 folderId ⇒ 400").isEqualTo(400);
        assertThat(get("/api/v1/favorites?folderId=abc", me.token).getStatusCode().value())
                .as("folderId 非数字 ⇒ 400（与缺参同源，由 Spring 参数绑定拦）").isEqualTo(400);
        assertThat(list(me.token, mine, null, null).getStatusCode().value())
                .as("自己的夹 ⇒ 200").isEqualTo(200);
    }

    @Test
    @DisplayName("★他人的「非空」夹 ⇒ 403：判据是归属，不是「有没有条目」")
    void 他人非空夹仍然403() {
        TestUser me = register("13800004013", "甲");
        TestUser other = register("13800004014", "乙");
        long theirs = insertFolder(other.id, "乙的非空夹");
        insertItem(theirs, other.id, insertContent(other.id, "乙的内容", 0), 1);

        assertThat(oracleItemCount(theirs)).as("对照：该夹确实非空（≠ 0 条）").isEqualTo(1L);
        assertThat(list(me.token, theirs, null, null).getStatusCode().value())
                .as("★ 非空但别人的夹同样是 403 —— 防「total == 0 就 404」这类半吊子写法")
                .isEqualTo(403);
    }

    @Test
    @DisplayName("鉴权：未登录 → 401；坏 token → 401（夹内列表是'我的'私有视角）")
    void 夹内列表需登录() {
        TestUser me = register("13800004012", "鉴权用户");
        long folder = insertFolder(me.id, "夹");
        insertItem(folder, me.id, insertContent(me.id, "内容", 0), 1);

        assertThat(list(null, folder, null, null).getStatusCode().value())
                .as("未登录不得看别人的/我的收藏夹内容 ⇒ 401").isEqualTo(401);
        assertThat(list("not-a-jwt", folder, null, null).getStatusCode().value())
                .as("坏 token ⇒ 401").isEqualTo(401);
        assertThat(list(me.token, folder, null, null).getStatusCode().value()).isEqualTo(200);
    }

    // ========================================================================
    // 6. 形状契约
    // ========================================================================

    @Test
    @DisplayName("★形状契约：信封恰好 5 键；条目恰好 {id, contentId, favoriteTime, invalid, title, coverUrl, authorName, authorId}")
    void 形状契约() {
        TestUser me = register("13800004013", "形状用户");
        long folder = insertFolder(me.id, "唯一夹");
        insertItem(folder, me.id, insertContent(me.id, "内容", 0), 1);

        JsonNode data = Envelope.data(list(me.token, folder, null, null));
        assertThat(data.propertyNames())
                .as("分页信封字段集一次性冻结（PageResult 是跨域共享信封）")
                .containsExactlyInAnyOrder("list", "total", "page", "pageSize", "totalPages");
        assertThat(data.path("list").size()).isEqualTo(1);
        assertThat(data.path("list").get(0).propertyNames())
                .as("条目只给'渲染一张卡片 + 移出 + 跳作者空间'所必需的字段（多一个 = 把别处信息带出来）")
                .containsExactlyInAnyOrder("id", "contentId", "favoriteTime", "invalid",
                        "title", "coverUrl", "authorName", "authorId");
    }

    // ========================================================================
    // HTTP
    // ========================================================================

    private ResponseEntity<String> list(String token, long folderId, String page, String pageSize) {
        // `T58` 契约变更：路径换成 GET /api/v1/favorites，folderId/page/pageSize 仍在 query
        // （collection 上的过滤条件，接口契约.md §2.3）。
        StringBuilder url = new StringBuilder("/api/v1/favorites?folderId=").append(folderId);
        if (page != null) {
            url.append("&page=").append(page);
        }
        if (pageSize != null) {
            url.append("&pageSize=").append(pageSize);
        }
        return get(url.toString(), token);
    }

    private ResponseEntity<String> remove(String token, long folderId, long... contentIds) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("folderId", String.valueOf(folderId));
        StringBuilder joined = new StringBuilder();
        for (long id : contentIds) {
            if (joined.length() > 0) {
                joined.append(',');
            }
            joined.append(id);
        }
        form.add("contentIds", joined.toString());
        return deleteQuery("/api/v1/favorites", form, token);
    }

    private static List<Long> contentIds(JsonNode list) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : list) {
            ids.add(item.path("contentId").asLong());
        }
        return ids;
    }

    private static List<String> titles(JsonNode list) {
        List<String> titles = new ArrayList<>();
        for (JsonNode item : list) {
            titles.add(item.path("title").asString());
        }
        return titles;
    }

    private static List<String> favoriteTimes(JsonNode list) {
        List<String> times = new ArrayList<>();
        for (JsonNode item : list) {
            times.add(item.path("favoriteTime").asString());
        }
        return times;
    }

    private static JsonNode itemByContentId(JsonNode list, long contentId) {
        for (JsonNode item : list) {
            if (item.path("contentId").asLong() == contentId) {
                return item;
            }
        }
        return null;
    }

    /**
     * 取条目，**必须在**（找不到 ⇒ 报出"缺了哪条"，而不是让下游 NPE）。
     *
     * <p>★ 为什么不用 {@code assertThat(...).isNotNull()}：注入 INNER JOIN 这类缺陷时，
     * 条目是**整行消失**，下游直接 NPE —— 失败信息里看不到"少了哪一条"。
     * 这里把"应当在"显式成一条断言，反向验证时失败原因一眼可见。
     */
    private static JsonNode requireItem(JsonNode list, long contentId) {
        JsonNode item = itemByContentId(list, contentId);
        if (item == null) {
            throw new AssertionError("列表里应当有 contentId=" + contentId
                    + " 的条目，实际只有：" + contentIds(list));
        }
        return item;
    }

    // ========================================================================
    // 夹具与独立 oracle（都直连 DB，不经接口）
    // ========================================================================

    private TestUser register(String phone, String username) {
        String token = registerAndGetToken(phone, username, PASSWORD);
        return new TestUser(userIdOf(phone), token);
    }

    private record TestUser(long id, String token) {
    }

    /** ★ 独立 oracle：夹内收藏记录数（数的是**记录行**，含失效）。 */
    private long oracleItemCount(long folderId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM favorite_item WHERE folder_id = ?", Long.class, folderId);
        return n == null ? 0L : n;
    }

    /**
     * 从 {@code GET /api/v1/favorite-folders} 的响应里取某个夹的 {@code itemCount}
     * （跨端点同口径断言用；夹不在列表里 ⇒ 直接报出实际 id 集，而不是让下游 NPE）。
     */
    private static long folderItemCount(JsonNode folders, long folderId) {
        for (JsonNode folder : folders) {
            if (folder.path("id").asLong() == folderId) {
                return folder.path("itemCount").asLong();
            }
        }
        throw new AssertionError("夹列表里应当有 id=" + folderId + " 的夹，实际：" + folders);
    }

    /**
     * 插入一条**可装配**（content 域视角）的内容：视频行 + 封面行 —— 列表里是正常卡片。
     *
     * <p>★ 视频行是 R-11 口径的判据前提：content 域对 {@code type = 1} 要求至少一行视频媒体
     * （{@code ContentCache.buildContentMedia}），缺了就是"媒体损坏 ⇒ 装不出来 ⇒ 占位"。
     * 夹具按"完整可播放的视频内容"造，才能断言"正常卡片有标题 / 封面 / 作者"。
     */
    private long insertContent(long authorId, String title, int isDeleted) {
        long contentId = insertContentRow(authorId, title, isDeleted, 1);
        insertMedia(contentId, "/upload/video/" + contentId + ".mp4", 1, 1);
        insertMedia(contentId, "/upload/cover/" + contentId + ".png", 3, 0);
        return contentId;
    }

    /** 插入一条"装不出来"的内容：视频行缺失（{@code is_deleted = 0}，只有封面行）—— R-11 钉子用。 */
    private long insertUnbuildableContent(long authorId, String title) {
        long contentId = insertContentRow(authorId, title, 0, 1);
        insertMedia(contentId, "/upload/cover/" + contentId + ".png", 3, 0);
        return contentId;
    }

    /** 插入一条未知 type 的内容（数据损坏态；content 域装载的 default 分支直接折叠）。 */
    private long insertUnknownTypeContent(long authorId, String title) {
        long contentId = insertContentRow(authorId, title, 0, 99);
        insertMedia(contentId, "/upload/cover/" + contentId + ".png", 3, 0);
        return contentId;
    }

    private long insertContentRow(long authorId, String title, int isDeleted, int type) {
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO content (user_id, type, title, description, is_deleted) VALUES (?, ?, ?, ?, ?)",
                    new String[]{"id"});
            ps.setLong(1, authorId);
            ps.setInt(2, type);
            ps.setString(3, title);
            ps.setString(4, "T6 测试描述");
            ps.setInt(5, isDeleted);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        assertThat(key).as("content 插入必须回填自增 id").isNotNull();
        return key.longValue();
    }

    /** 插一行媒体（type：1 视频 / 2 图片 / 3 封面）。 */
    private void insertMedia(long contentId, String url, int type, int sort) {
        jdbcTemplate.update(
                "INSERT INTO content_media (content_id, url, type, sort) VALUES (?, ?, ?, ?)",
                contentId, url, type, sort);
    }

    /**
     * 插入一条收藏记录，收藏时间用 **DB 时钟**造（{@code NOW() - INTERVAL n DAY}）。
     *
     * <p>⚠️ 不用 JVM 时间：容器 MySQL 是 UTC、JVM 是 +08，两者混用会让"倒序"用例
     * 在边界上（相差 8 小时内）出现**看似正确实则错位**的结果。
     */
    private void insertItem(long folderId, long userId, long contentId, int daysAgo) {
        jdbcTemplate.update(
                "INSERT INTO favorite_item (folder_id, user_id, content_id, create_time) "
                        + "VALUES (?, ?, ?, NOW() - INTERVAL ? DAY)",
                folderId, userId, contentId, daysAgo);
    }

    /** 把收藏时间钉到**固定的** datetime（同秒并列用例用；字面量同样是 DB 侧的值，不经 JVM）。 */
    private void insertItemAt(long folderId, long userId, long contentId, String createTime) {
        jdbcTemplate.update(
                "INSERT INTO favorite_item (folder_id, user_id, content_id, create_time) VALUES (?, ?, ?, ?)",
                folderId, userId, contentId, createTime);
    }

    private long insertFolder(long userId, String name) {
        GeneratedKeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO favorite_folder (user_id, name) VALUES (?, ?)", new String[]{"id"});
            ps.setLong(1, userId);
            ps.setString(2, name);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        assertThat(key).as("favorite_folder 插入必须回填自增 id").isNotNull();
        return key.longValue();
    }
}
