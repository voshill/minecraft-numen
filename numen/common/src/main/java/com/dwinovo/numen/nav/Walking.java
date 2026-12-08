package com.dwinovo.numen.nav;

import com.dwinovo.numen.pathing.spec.RouteSpec;

import net.minecraft.server.level.ServerLevel;

/**
 * 走路的规格:模型的 {@code numen.move.walk}、{@code fly}(走起飞点、最后一截与创造飞行的搜索)、{@code away}、{@code follow} 和动手的活替自己走过去都用这一份,只此一处。
 *
 * <p>默认可挖可搭,只看价钱——能走就不挖,绕太远才挖;垫路用出厂的 {@code numen:throwaway} 料({@link ThrowawayBlocks#factory})。
 * 能不能动哪一格不在这里判:权限层说禁止的格规划时是墙,要问的格加价、动手那一刻才问,主人不答应的格这一趟里当墙
 * ({@link Trip})。观察模式下权限层拒一切改动,她自然只走。
 *
 * <p>方块归属只由权限层裁决,导航不再把所有有建造记录的格子额外禁掉。
 */
public final class Walking {

    private Walking() {}

    /** 她在 {@code level} 里走路的规格。在主线程上调(记号表在搜索线程上只读)。 */
    public static RouteSpec spec(ServerLevel level) {
        return RouteSpec.defaults().edit().changes(true).build();
    }
}
