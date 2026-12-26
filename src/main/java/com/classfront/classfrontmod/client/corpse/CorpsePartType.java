package com.classfront.classfrontmod.client.corpse;

/**
 * 布娃娃部位的大类。
 *
 * <p>只有躯干和头带特殊语义：爆炸死亡时躯干会被额外施加随机自旋，头部在自己死亡时
 * 会成为相机锚点。四肢只是普通刚体。</p>
 */
public enum CorpsePartType {
    HEAD,
    BODY,
    ARM,
    LEG
}
