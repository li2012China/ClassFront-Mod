package com.classfront.classfrontmod.client.corpse;

/** 一块几何是否参与刚体尺寸的累积。 */
public enum PieceKind {
    /** 实体河起作用的基础方块，碰撞体积从这些 cube 合并而来。 */
    BASIC,
    /** 纯装饰（盔甲第二层、帽子），只渲染不撑大碰撞体。 */
    DECOR
}
