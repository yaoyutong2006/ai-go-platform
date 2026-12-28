package com.aigo.platform.ai;

import java.util.List;

/**
 * KataGo 一次搜索（genmove / analyze）返回的分析数据。
 * <p>
 * 说明：引擎配置了 reportAnalysisWinratesAs = SIDETOMOVE，因此
 * winrate / scoreLead / ownership 均为「当前行棋方视角」的原始值：
 * winrate ∈ [0,1]，scoreLead 正数表示行棋方领先，ownership 正数表示行棋方拥有。
 * 转换到黑方视角由 {@link KataGoService} 统一处理。
 */
public record KataGoAnalysis(
        int visits,
        double winrate,
        double scoreLead,
        double[] ownership,
        List<KataGoMoveInfo> candidates,
        String bestMove,
        boolean pass,
        boolean resign
) {
}
