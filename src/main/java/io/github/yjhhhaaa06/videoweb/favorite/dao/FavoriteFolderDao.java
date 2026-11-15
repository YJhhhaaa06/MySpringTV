package io.github.yjhhhaaa06.videoweb.favorite.dao;

import io.github.yjhhhaaa06.videoweb.favorite.model.FolderOwnerAndItemCount;
import io.github.yjhhhaaa06.videoweb.favorite.model.entity.FavoriteFolder;
import io.github.yjhhhaaa06.videoweb.favorite.model.vo.FavoriteFolderVO;
import io.github.yjhhhaaa06.videoweb.favorite.model.vo.PublicFavoriteFolderVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 收藏夹数据访问（表 {@code favorite_folder}，V2 建）。
 *
 * <h2>SQL 随使用它的任务逐个补（T1 建骨架时不写无主 SQL）</h2>
 * T2 补入夹 CRUD 五条；**T3 补入他人公开夹查询与"部分更新"（改名 + 私密开关）**；
 * 其余归后续任务（T4 移出与移动）。本仓纪律是**不提前写无主代码/无主 SQL**（口径源自迁移期的"不搬无主代码"）。
 *
 * <h2>建表时的三条约束（写 SQL 前先读，别在下游重复推导）</h2>
 * <ul>
 *   <li>★ {@code uk_user_default (user_id, default_uniq)} —— <b>每用户至多一个默认夹</b>。
 *       {@code default_uniq} 是 VIRTUAL 生成列：默认夹 {@code 1}、自建夹 {@code NULL}，
 *       靠"唯一索引不约束 NULL"让自建夹可多条。R-01 的**懒建**（首次收藏才建默认夹）
 *       并发重复只能靠它兜住 —— {@code INSERT ... WHERE NOT EXISTS} 兜不住（两个事务都能
 *       查到"不存在"）。故建默认夹应写 {@code INSERT ... ON DUPLICATE KEY UPDATE}
 *       或捕获 {@code DuplicateKeyException} 后重查，**不要**写成"先 SELECT 后 INSERT"。
 *       ⚠️ 本任务（T2）**不建默认夹** —— 懒建的落点是"首次收藏"（T4）；
 *       T2 只消费 {@code is_default}（判"默认夹不可删"）。</li>
 *   <li>列表查询（{@code WHERE user_id = ?}）**用 {@code uk_user_default} 的前导列即可**，
 *       表上刻意没有单独的 {@code idx_user}（冗余索引）。</li>
 *   <li>{@code is_private}（0 公开 / 1 私密）与 {@code description} 在建表时就带了
 *       （R-05：后补要 V3 + 存量回填）；私密的**可观察落点**不在这里，而在他人视角端点。</li>
 * </ul>
 *
 * <h2>SQL 清单（各端点用哪条；T2 五条 + T3 一条 + T4 两条 + T16 一条，更新路径在 T3 由 {@code updateName} 升级为部分更新）</h2>
 * <table>
 *   <caption>方法 ↔ 端点</caption>
 *   <tr><th>方法</th><th>服务于</th></tr>
 *   <tr><td>{@link #insertFolder}</td><td>{@code POST /api/v1/favorite-folders}</td></tr>
 *   <tr><td>{@link #countCustomFoldersByUserId}</td><td>{@code POST /api/v1/favorite-folders} 的**个数上限**判定（T16；无对应端点）</td></tr>
 *   <tr><td>{@link #findByUserIdWithItemCount}</td><td>{@code GET /api/v1/favorite-folders}（含私密）</td></tr>
 *   <tr><td>{@link #findPublicByUserIdWithItemCount}</td><td>{@code GET /api/v1/users/{id}/favorite-folders}（<b>过滤私密</b>）</td></tr>
 *   <tr><td>{@link #findById}</td><td>改名 / 改私密 / 删除 / 收藏与移动前的归属与类别校验</td></tr>
 *   <tr><td>{@link #findOwnerAndItemCount}</td><td>{@code GET /api/v1/favorites} 的**准入 + total**（一次取回，替代 {@code findById} + {@code FavoriteItemDao#countByFolderId} 两条）</td></tr>
 *   <tr><td>{@link #updateNameAndPrivacy}</td><td>{@code PUT /api/v1/favorite-folders/{id}}（部分更新）</td></tr>
 *   <tr><td>{@link #deleteById}</td><td>{@code DELETE /api/v1/favorite-folders/{id}}（条目由 {@code FavoriteItemDao} 同事务删）</td></tr>
 *   <tr><td>{@link #insertDefaultFolderIfAbsent} + {@link #findDefaultFolderId}</td>
 *       <td>{@code POST /api/v1/favorites} 未带 {@code folderId} 时的默认夹懒建（R-01，T4）</td></tr>
 * </table>
 *
 * <p>⚠️ 删除自建夹要**一并删条目**（R-02）；删夹与删条目必须同事务
 * （见 {@code architecture/tech/transaction/事务边界.md}）——事务边界在 {@code FavoriteService.deleteFolder}。
 */
@Mapper
public interface FavoriteFolderDao {

    /**
     * 新建收藏夹（**只能是自建夹**：{@code is_default} 走表默认 0）。
     *
     * <p>⚠️ 默认夹**不在这里建**：R-01 拍板懒建、落点是"首次收藏"（T4），
     * 那里才需要 {@code ON DUPLICATE KEY UPDATE} / 撞键重查那一套（唯一键 {@code uk_user_default}）。
     * 本方法建的夹 {@code default_uniq = NULL}，不受唯一键约束 ⇒ 同一用户可建任意多个、也可重名。
     *
     * @param name 已由 service 校验（非空白、≤ 100 字符 —— 与列 {@code varchar(100)} 对齐）
     * @return 受影响行数（正常恒为 1）
     */
    int insertFolder(@Param("userId") long userId, @Param("name") String name);

    /**
     * 按 id 取回一个夹（归属 + 类别），供改名 / 删除前校验。
     *
     * <p>返回 {@link FavoriteFolder} 而不是布尔：调用方既要判"在不在"，
     * 又要判"是不是我的"（403）与"是不是默认夹"（409），一次取回省掉重复查询。
     *
     * @return 无该行 ⇒ {@code null}
     */
    FavoriteFolder findById(@Param("id") long id);

    /**
     * 夹内分页的**准入 + 总数**（2026-11-15）：一条语句同时回答「夹在不在 / 是不是我的 / 有多少条」。
     *
     * <h2>★ 为什么合并（原先 {@link #findById} + {@code FavoriteItemDao#countByFolderId} 两条）</h2>
     * 两条查询在服务层**串行**执行、且都只为拿"一个整数级别的信息"（{@code user_id} / {@code COUNT}）。
     * 合并后：少一次往返；"夹不存在"与"不是我的"仍**可分**——{@code LEFT JOIN + GROUP BY f.id}
     * 让空夹也有一行，于是"无行"只可能等于"夹不存在"（404），行在但 {@code user_id} 不符即 403。
     * 实测（2026-11-15，容器 MySQL，21 夹 × 500 条）：SQL 段 3 条 → 2 条，
     * {@code total} + 页内行两段合计 −23%~−30%；数字与取舍见 {@code favorite-已知代价}。
     *
     * <h2>口径</h2>
     * <ul>
     *   <li>{@code itemCount} 数的是 {@code favorite_item} 行（**含**失效条目，R-07）——
     *       与 {@link #findByUserIdWithItemCount} 的 {@code itemCount}、以及
     *       {@code FavoriteItemDao#countByFolderId} 三处必须同口径；</li>
     *   <li>⚠️ <b>只给读路径用</b>：写路径（改名 / 删夹 / 封面）仍走 {@link #findById}
     *       —— 它们要整行（{@code cover_ref} / {@code is_default}），不是条目数。</li>
     * </ul>
     *
     * @param id 目标夹 id
     * @return 夹主 + 条目数；**夹不存在 ⇒ {@code null}**（调用方据此 404）
     */
    FolderOwnerAndItemCount findOwnerAndItemCount(@Param("id") long id);

    /**
     * 我的收藏夹列表（含每夹条目数），**含私密夹**（favorite.md §三）。
     *
     * <h2>为什么用 LEFT JOIN + GROUP BY 而不是"先查夹再逐夹 COUNT"</h2>
     * 后者是 N+1（★ T16 起自建夹有 20 个的个数上限 ⇒ N ≤ 21，量已可控，但"一条 SQL 取回全部"仍是对的形态 ——
     * 逐夹 COUNT 要多付 N 次往返）。这里一条 SQL 取回全部，
     * 且 {@code COUNT(i.id)} 挂在 {@code LEFT JOIN} 上：
     * <ul>
     *   <li>空夹得 {@code 0} 而不是**整行消失**（{@code INNER JOIN} 会让空夹从列表里掉出去，
     *       用户会以为夹没了）；</li>
     *   <li>失效内容的记录照样计数（R-07）—— 这条 SQL **根本不访问 content 表**，
     *       自然不存在"要不要排除已删内容"的分支。</li>
     * </ul>
     *
     * <p><b>顺序是契约</b>：默认夹置顶，其余按 {@code id} 升序（即创建顺序）。
     * {@code id} 与 {@code create_time} 同序（自增 + 同一条 INSERT 落库），故等价于
     * "先建的在前"。前端/他人视角（T3）复用同一顺序。
     *
     * @param userId 当前登录用户（只返回他自己的夹 —— 私密夹的可观察面在这里"看不见"，
     *               它由 T3 的公开端点负责过滤）
     */
    List<FavoriteFolderVO> findByUserIdWithItemCount(@Param("userId") long userId);

    /**
     * 他人视角的公开夹列表（{@code GET /api/v1/users/{id}/favorite-folders}）——
     * 与"我的夹列表"**同口径、同顺序**，只多一个过滤：{@code is_private = 0}。
     *
     * <h2>★ 为什么与 {@link #findByUserIdWithItemCount} 是两条 SQL，而不是一条带开关的</h2>
     * R-08 明确否决"给 {@code folder/list} 加可选 {@code userId}、靠传没传分流"的形态：
     * 分支写错就是**直接泄露私密夹**。两条独立 SQL 让"过滤私密"这件事只存在于**这一条**上，
     * 从而可以单独给它做"去掉 {@code is_private = 0} ⇒ 测试变红"的反向验证
     * （T3 验收要求；T8 会复核）。
     *
     * <p>⚠️ <b>过滤条件是 {@code is_private = 0}（显式要求"公开"），不是 {@code != 1}</b>：
     * 列是 {@code tinyint NOT NULL}、当前值域只有 0/1，两种写法今天等价；但 {@code = 0} 表达的是
     * "只有确认为公开的才出现"——将来若值域扩了（如 2 = 草稿），默认对外**不泄露**。
     *
     * <p>顺序、{@code LEFT JOIN}、{@code COUNT(i.id)} 的全部理由同上一方法（空夹留行、
     * 失效记录照算、默认夹置顶 + 创建序），此处不复制。
     *
     * <p>⚠️ <b>不校验 {@code userId} 是否存在</b>：不存在 ⇒ 空列表（空态是合法状态，
     * 同 R-01 的懒建口径）；返回 404 反而会给"这个用户存不存在"开探测口。
     *
     * @param userId 被查看的用户 id（**与当前登录用户无关**；匿名请求也走这条）
     */
    List<PublicFavoriteFolderVO> findPublicByUserIdWithItemCount(@Param("userId") long userId);

    /**
     * 该用户的**自建夹个数**（T16：夹数上限的判定面 —— 只被写路径消费）。
     *
     * <h2>★ 为什么另起一条窄 COUNT，而不是复用列表查询的"点数"</h2>
     * {@link #findByUserIdWithItemCount} 是 {@code LEFT JOIN + GROUP BY} 的**聚合**
     * （它的产物是"每夹条目数"，为 {@code /folder/list} 而写）⇒ 借它数个数要付两次代价：
     * 一趟聚合 + 一堆用不上的条目数，而这里要的只是一个整数。
     * 同 {@code FavoriteItemDao.existsByUserAndContent} 的取舍 ——"**为轻量判定另起一条窄查询**"，
     * 别把别的用途的 SQL 借过来凑（顺手改它的列还会连带影响那条端点的形状）。
     *
     * <h2>口径（{@code favorite.md} §八）</h2>
     * <ul>
     *   <li>★ <b>只数自建夹</b>（{@code is_default = 0}）：默认夹**不计入** 20 的上限 ——
     *       它由 R-01 懒建、用户删不掉，若计入就会出现"（夹数满时）默认夹建不出来"这类
     *       <b>不自愈的死局</b>（会重演 I-08 的前端互锁）；</li>
     *   <li>只按 {@code user_id} 过滤 ⇒ 命中 {@code uk_user_default (user_id, default_uniq)}
     *       的<b>前导列</b>（表上刻意没有单独的 {@code idx_user}，见 V2 的注释）。
     *       ⚠️ <b>实测（dev 库 {@code EXPLAIN}，2026-10-14）</b>：{@code type=ref} /
     *       {@code key=uk_user_default} / {@code Extra="Using where"} —— <b>不是覆盖索引</b>
     *       （{@code is_default} 不在该索引里 ⇒ 要回表取行再过滤）。写成
     *       {@code default_uniq IS NULL}（在值域 0/1 下与 {@code is_default = 0} 等价）才能拿到
     *       {@code Extra="Using where; Using index"}，但那把查询**绑到生成列的语义**上
     *       ⇒ 沿用显式可读的 {@code is_default = 0}（同公开夹那条用 {@code is_private = 0}
     *       而不是 {@code != 1} 的理由）。
     *       ⚠️ 代价量级 = 候选行 = 该用户的夹数（上限 21 行）⇒ 回表无所谓。
     *       ★ <b>别按索引形状推断访问计划</b>（I-06 的教训）—— 本行是实测值，不是推断值；</li>
     *   <li><b>不碰</b> {@code favorite_item}：夹数是"夹的行数"，与夹内有多少内容无关
     *       （后者走 {@code FavoriteItemDao.countByFolderId}，或读路径的
     *       {@link #findOwnerAndItemCount} / {@link #findByUserIdWithItemCount}）。</li>
     * </ul>
     *
     * <p>⚠️ <b>它是"软上限"的判定输入</b>：本查询与随后的 {@code INSERT} 之间没有锁，
     * 真并发下可越界（≤ 并发请求数、越界后自限）。这是用户 2026-10-14 拍板接受的取舍，
     * 完整论证（含"为什么不上行锁"）见 {@code FavoriteLimitProperties} 类注释与
     * {@code favorite-已知代价.md} 的 <b>F-23</b> 条。
     *
     * @param userId 当前登录用户
     * @return 自建夹个数（一个都没有 ⇒ 0）
     */
    int countCustomFoldersByUserId(@Param("userId") long userId);

    /**
     * 部分更新：改名 / 私密开关（**给了才改**，至少给一个 —— 空更新由 service 拦成 400）。
     *
     * <p>★ 两个字段**一并**交给这条动态 SQL，而不是拆成 {@code updateName} + {@code updateIsPrivate}
     * 两条让 service 挑着调：后者在"两个字段都给"时是**两条 UPDATE**，彼此无原子性
     * （第一条成功、第二条失败就留下半改状态），还要求 service 里再长出一段"挑哪几条"的分支。
     * 动态 {@code <set>} 生成的仍是**一条 SQL**——单写即原子，与 T2 的"各只有一条写 ⇒ 不加事务"一致。
     *
     * <p>⚠️ **不带 {@code user_id} 条件**：归属校验在 service 里**先做**（{@code findById} 判 404/403），
     * 再按 id 写。理由：把校验塞进 {@code WHERE user_id = ?} 会让"不是我的夹"与"改了但值没变"
     * 都表现为 0 行，**两种情况分不开**（MySQL 的 UPDATE 对"值未变化"同样返回 0）。
     *
     * <p>默认夹**可以改名、也可以设私密**（B 站如此；favorite-需求.md只规定"默认夹删不掉"）。
     *
     * @param name      新夹名；{@code null} = 本次不改名（已由 service 校验非空白、≤ 100）
     * @param isPrivate 私密开关；{@code null} = 本次不动它
     * @return 受影响行数（值未变化时为 0，属正常，调用方不据此判失败）
     */
    int updateNameAndPrivacy(@Param("id") long id,
                             @Param("name") String name,
                             @Param("isPrivate") Boolean isPrivate);

    /**
     * 自定义封面整体替换（V12 / R-33）：上传写新 URL，恢复自动写 {@code null}。
     *
     * <p>★ 归属校验在 service 先做（{@link #findById} ⇒ 404/403），本语句只按 id 写。
     * 上传路径下返回 0 行 = 夹在 check 之后被并发删掉 ⇒ 调用方删新文件并 404；
     * 恢复路径下 0 行也可能是"本来就没自定义封面"⇒ 幂等成功，不据此报错。
     *
     * @param id       目标夹（调用方保证存在且属于当前用户）
     * @param coverRef 新自定义封面 URL；{@code null} = 恢复自动
     * @return 受影响行数（值未变化 / 夹已消失时可能为 0）
     */
    int updateCoverRef(@Param("id") long id, @Param("coverRef") String coverRef);

    /**
     * 删除夹行（硬删）。
     *
     * <p>⚠️ <b>条目由 {@code FavoriteItemDao.deleteByFolderId} 在**同一事务**里先删</b>
     * （R-02：删夹一并删条目）。两个 DAO 两次写必须同进同退，
     * 否则会留下"夹没了、条目还在"的孤儿（夹内列表按 {@code folder_id} 查，用户永远看不到它们，
     * 但收藏数 {@code COUNT(DISTINCT user_id)} 会**把它们算进去** —— 静默脏数据）。
     *
     * @return 受影响行数（正常恒为 1）
     */
    int deleteById(@Param("id") long id);

    /**
     * 默认夹懒建的"存在才跳过"插入（T4，R-01）：默认夹不存在则建，已存在则**原样不动**。
     *
     * <h2>★ 为什么必须是 {@code ON DUPLICATE KEY UPDATE}，不能"先 SELECT 后 INSERT"</h2>
     * R-01 懒建 = 「首次收藏时建默认夹」。两个并发的首次收藏都能 SELECT 到"不存在"，
     * 随后各自 INSERT ⇒ 重复建夹——兜住它的**唯一手段**是唯一键
     * {@code uk_user_default (user_id, default_uniq)}（R-09；生成列 {@code default_uniq}
     * 让"同一用户多条自建夹、至多一条默认夹"能用一个键表达）。
     * 本语句撞上该键时走 {@code id = id} 的**无变化赋值**（MySQL 要求 ON DUPLICATE KEY
     * 必须带赋值；对自身赋值不改动任何列），效果即"已存在则跳过"——**不抛异常**，
     * 调用方随后用 {@link #findDefaultFolderId} 取回夹 id，两个并发请求都拿到同一条。
     *
     * <p>⚠️ 本语句建成的是**默认夹**（{@code is_default = 1}），与
     * {@link #insertFolder}（永远自建夹）是两条路径，别混用。
     *
     * @param userId 归属用户（唯一键的判别主体）
     * @param name   默认夹名（service 常量「默认收藏夹」；用户之后可照常改名）
     */
    void insertDefaultFolderIfAbsent(@Param("userId") long userId, @Param("name") String name);

    /**
     * 取默认夹 id（懒建的第二步：先 {@link #insertDefaultFolderIfAbsent} 再查）。
     *
     * <p>★ 按业务键查（{@code user_id + is_default = 1}）而非连接状态（{@code LAST_INSERT_ID}）：
     * 两条 mapper 调用在不加事务时可能各借各的连接，连接级函数会取到别人的值；
     * 业务键查询与连接无关，服务层的懒建序列因此**不需要**为它套事务。
     *
     * @return 默认夹 id；该用户没有默认夹时为 {@code null}
     *        （懒建序列里正常不会发生——插入要么新建要么撞键跳过；service 对此有守卫）
     */
    Long findDefaultFolderId(@Param("userId") long userId);
}
