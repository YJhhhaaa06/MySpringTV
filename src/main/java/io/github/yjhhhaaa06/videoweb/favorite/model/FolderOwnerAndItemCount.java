package io.github.yjhhhaaa06.videoweb.favorite.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 夹内分页的**准入 + 总数**一行投影（2026-11-15）。
 *
 * <p>只服务 {@code FavoriteFolderDao#findOwnerAndItemCount}：一条 {@code LEFT JOIN + GROUP BY}
 * 同时回答三件事——「夹在不在」（无行 ⇒ 404）、「是不是我的」（{@code userId} 不符 ⇒ 403）、
 * 「有多少条」（{@code itemCount}，与 {@code COUNT(i.id)} 同口径，**含**失效条目，R-07）。
 *
 * <h2>为什么把两件事并成一行</h2>
 * 原先"我的"夹内分页要串行跑两条查询（{@code findById} 判归属 + {@code countByFolderId} 取 total）。
 * 两条都在同一请求里、且都只需一个整数级别的信息 ⇒ 合并成一条，少一次往返。
 * 实测（2026-11-15，容器 MySQL，21 夹 × 500 条）：SQL 段 3 条 → 2 条，{@code total} 与
 * 页内行两段合计 −23%~−30%；数字与取舍见 {@code favorite-已知代价}。
 *
 * <p>⚠️ 它**不是** API 形状、不进任何 VO；也**不要**拿它替代写路径的
 * {@code requireOwnedFolder} —— 那里要的是整行（改名 / 删夹 / 封面都要读 {@code cover_ref}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FolderOwnerAndItemCount {

    /** 夹主（{@code favorite_folder.user_id}，NOT NULL；保留包装类型以便"无行"用 null 表达）。 */
    private Long userId;

    /** 夹内**收藏记录数**（含已失效内容的记录，R-07）。≤ 容量上限（默认夹 5000）⇒ {@code int} 足够。 */
    private Integer itemCount;
}
