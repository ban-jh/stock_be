package org.shaloman.pj.engine;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 전략 설정 JSON(schemaVersion 1)의 필수 키와 값 범위를 검사합니다. 틀린 곳을 모두 모아 한 번에 알려 줍니다.
 * 숫자 기본값을 채우지 않습니다. 수수료·세율 같은 값은 사용자가 확인해 넣어야 합니다.
 * <p>
 * 범위는 "명백히 잘못된 값"을 막기 위한 넓은 한계이며 권장값이 아닙니다(예: 수수료율 5% 이상은 입력 실수로 봄).
 * 전략 저장({@code StrategyService.create}), 백테스트 실행, PAPER 실행 때마다 같은 검사를 거칩니다.
 */
public final class StrategyConfigValidator {
    /** 지금까지 발견한 오류 문장. 검사를 멈추지 않고 끝까지 모읍니다. */
    private final List<String> errors = new ArrayList<>();

    private StrategyConfigValidator() {}

    /**
     * 설정 JSON을 검사하고 엔진용 객체로 바꿉니다.
     *
     * @param root {@code aim_strategy.config_json}을 읽은 JSON
     * @return 검증된 설정
     * @throws IllegalArgumentException 틀린 곳이 하나라도 있으면. 메시지에 모든 오류를 "; "로 이어 붙임(API는 400으로 응답)
     */
    public static StrategyConfig parse(JsonNode root) {
        StrategyConfigValidator v = new StrategyConfigValidator();
        StrategyConfig config = v.read(root);
        if (!v.errors.isEmpty()) {
            throw new IllegalArgumentException("전략 설정이 올바르지 않습니다: " + String.join("; ", v.errors));
        }
        return config;
    }

    /** 각 항목을 읽으며 오류를 모읍니다. 오류가 있으면 반환값은 버려집니다(빈 자리는 0으로 채워 둠). */
    private StrategyConfig read(JsonNode root) {
        if (root == null || !root.isObject()) {
            errors.add("설정은 JSON 객체여야 합니다");
            return null;
        }
        int schemaVersion = integer(root, "schemaVersion", 1, 1);
        String market = text(root, "market");
        if (market != null && !"KR".equals(market)) errors.add("market은 KR만 지원합니다");
        int rebalance = integer(root, "rebalanceEveryTradingDays", 1, 20);

        JsonNode u = object(root, "universe");
        StrategyConfig.Universe universe = new StrategyConfig.Universe(
                integer(u, "universe.liquidityLookbackDays", 1, 250),
                number(u, "universe.minAvgTradingValueKrw", 0, 1e13, true),
                integer(u, "universe.volatilityLookbackDays", 2, 250),
                integer(u, "universe.universeSize", 1, 500),
                bool(u, "universe.excludeZeroVolumeDays"));

        JsonNode e = object(root, "entry");
        StrategyConfig.EntryType type = null;
        String typeText = text(e, "entry.type");
        if (typeText != null) {
            try {
                type = StrategyConfig.EntryType.valueOf(typeText.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                errors.add("entry.type은 MOMENTUM, BREAKOUT, OVERSOLD_RSI, MOMENTUM_AND_BREAKOUT 중 하나여야 합니다");
            }
        }
        // 신호 종류에 필요한 값만 필수로 검사하고, 쓰지 않는 값은 0으로 둠
        int lookback = 0, breakout = 0, rsiPeriod = 0;
        double volumeMultiplier = 0, rsiThreshold = 0;
        if (type == StrategyConfig.EntryType.MOMENTUM || type == StrategyConfig.EntryType.MOMENTUM_AND_BREAKOUT) {
            lookback = integer(e, "entry.lookbackDays", 1, 250);
        }
        if (type == StrategyConfig.EntryType.BREAKOUT || type == StrategyConfig.EntryType.MOMENTUM_AND_BREAKOUT) {
            breakout = integer(e, "entry.breakoutDays", 1, 250);
            volumeMultiplier = number(e, "entry.volumeMultiplier", 0, 20, false);
        }
        if (type == StrategyConfig.EntryType.OVERSOLD_RSI) {
            rsiPeriod = integer(e, "entry.rsiPeriod", 2, 100);
            rsiThreshold = number(e, "entry.rsiThreshold", 1, 99, true);
        }
        StrategyConfig.Entry entry = new StrategyConfig.Entry(type, lookback, breakout, volumeMultiplier, rsiPeriod, rsiThreshold);

        JsonNode x = object(root, "exit");
        StrategyConfig.Exit exit = new StrategyConfig.Exit(
                integer(x, "exit.holdTradingDays", 1, 250),
                number(x, "exit.stopLossPct", 0, 100, true));

        JsonNode s = object(root, "sizing");
        String sizingType = text(s, "sizing.type");
        if (sizingType != null && !"INVERSE_VOLATILITY".equals(sizingType)) errors.add("sizing.type은 INVERSE_VOLATILITY만 지원합니다");
        double maxWeight = number(s, "sizing.maxPositionWeight", 0, 1, false);
        // number()가 범위 밖일 때도 0을 돌려주므로, 값이 있는데 0이면 따로 알려 줌(중복 메시지가 나올 수 있음)
        if (maxWeight == 0 && s != null && s.has("maxPositionWeight")) errors.add("sizing.maxPositionWeight는 0보다 커야 합니다");
        StrategyConfig.Sizing sizing = new StrategyConfig.Sizing(sizingType,
                integer(s, "sizing.maxPositions", 1, 50), maxWeight,
                numberBelow(s, "sizing.minimumCashRatio", 0, 1));

        JsonNode c = object(root, "costs");
        StrategyConfig.Costs costs = new StrategyConfig.Costs(
                numberBelow(c, "costs.commissionRate", 0, 0.05),
                numberBelow(c, "costs.sellTaxRateKospi", 0, 0.05),
                numberBelow(c, "costs.sellTaxRateKosdaq", 0, 0.05),
                number(c, "costs.slippageBps", 0, 500, true));

        return new StrategyConfig(schemaVersion, market, rebalance, universe, entry, exit, sizing, costs);
    }

    /** 최상위 묶음(universe, entry 등). 없으면 오류를 남기고 null(하위 항목 검사는 건너뜀). */
    private JsonNode object(JsonNode parent, String key) {
        JsonNode node = parent.get(key);
        if (node == null || !node.isObject()) {
            errors.add(key + " 객체가 필요합니다");
            return null;
        }
        return node;
    }

    /**
     * 필수 값 하나를 꺼냅니다. path는 오류 문장용 전체 경로(예: "exit.stopLossPct")이며 마지막 이름으로 찾습니다.
     * 부모 묶음이 없으면 이미 오류를 남겼으므로 조용히 null.
     */
    private JsonNode field(JsonNode parent, String path) {
        if (parent == null) return null;
        String key = path.substring(path.lastIndexOf('.') + 1);
        JsonNode node = parent.get(key);
        if (node == null || node.isNull()) {
            errors.add(path + " 값이 필요합니다");
            return null;
        }
        return node;
    }

    /** 문자열 값. */
    private String text(JsonNode parent, String path) {
        JsonNode n = field(parent, path);
        if (n == null) return null;
        if (!n.isString()) {
            errors.add(path + "는 문자열이어야 합니다");
            return null;
        }
        return n.asString();
    }

    /** true/false 값. 문자열 "true"는 허용하지 않습니다. */
    private boolean bool(JsonNode parent, String path) {
        JsonNode n = field(parent, path);
        if (n == null) return false;
        if (!n.isBoolean()) {
            errors.add(path + "는 true 또는 false여야 합니다");
            return false;
        }
        return n.asBoolean();
    }

    /** min 이상 max 이하 정수. 1.5 같은 소수는 거부합니다. */
    private int integer(JsonNode parent, String path, int min, int max) {
        JsonNode n = field(parent, path);
        if (n == null) return 0;
        if (!n.isIntegralNumber() || n.asLong() < min || n.asLong() > max) {
            errors.add(path + "는 " + min + "~" + max + " 사이 정수여야 합니다");
            return 0;
        }
        return n.asInt();
    }

    /** max 이하 숫자. inclusiveMin=true면 min 이상, false면 min 초과여야 합니다. */
    private double number(JsonNode parent, String path, double min, double max, boolean inclusiveMin) {
        JsonNode n = field(parent, path);
        if (n == null) return 0;
        double v = n.isNumber() ? n.asDouble() : Double.NaN;
        boolean ok = !Double.isNaN(v) && (inclusiveMin ? v >= min : v > min) && v <= max;
        if (!ok) {
            errors.add(path + "는 " + (inclusiveMin ? min + " 이상 " : min + " 초과 ") + max + " 이하 숫자여야 합니다");
            return 0;
        }
        return v;
    }

    /** min 이상 maxExclusive 미만 숫자(비율처럼 상한 자체는 허용하지 않을 때). */
    private double numberBelow(JsonNode parent, String path, double min, double maxExclusive) {
        JsonNode n = field(parent, path);
        if (n == null) return 0;
        double v = n.isNumber() ? n.asDouble() : Double.NaN;
        if (Double.isNaN(v) || v < min || v >= maxExclusive) {
            errors.add(path + "는 " + min + " 이상 " + maxExclusive + " 미만 숫자여야 합니다");
            return 0;
        }
        return v;
    }
}
