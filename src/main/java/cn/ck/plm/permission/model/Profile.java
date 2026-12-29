/*
 * Copyright (c) 2026~2028 深圳乘恺科技有限公司
 * All rights reserved.
 *
 * @author Kiween.Hu; Roney.Liu
 */

package cn.ck.plm.permission.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * 四个预设档位（Profile）—— 代码常量，租户不可编辑。
 *
 * <p>这是「减法」的核心：角色不直接配权限位，而是映射到固定档位；
 * 不给管理员开放 ACL 编辑器。多档位命中时取<b>权限最大</b>者（并集，不做拒绝）。
 *
 * <pre>
 *   VIEWER       read
 *   REVIEWER     read + download
 *   CONTRIBUTOR  read + download + create + edit + checkout
 *   ADMIN        read + download + create + edit + checkout + delete
 * </pre>
 */
public enum Profile {

    VIEWER(1, EnumSet.of(Action.READ)),
    REVIEWER(2, EnumSet.of(Action.READ, Action.DOWNLOAD)),
    CONTRIBUTOR(3, EnumSet.of(Action.READ, Action.DOWNLOAD, Action.CREATE,
            Action.EDIT, Action.CHECKOUT)),
    ADMIN(4, EnumSet.allOf(Action.class));

    private final int rank;
    private final Set<Action> actions;

    Profile(int rank, Set<Action> actions) {
        this.rank = rank;
        this.actions = actions;
    }

    public int rank() {
        return rank;
    }

    /** 该档位是否允许某动作 */
    public boolean allows(Action action) {
        return action != null && actions.contains(action);
    }

    /** 解析档位名（大小写不敏感）；非法/空白返回 null */
    public static Profile fromCode(String code) {
        if (code == null || code.trim().isEmpty()) {
            return null;
        }
        try {
            return Profile.valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 取两者中权限更大者（null 视为无授权；不实现「拒绝优先」） */
    public static Profile max(Profile a, Profile b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.rank >= b.rank ? a : b;
    }
}
