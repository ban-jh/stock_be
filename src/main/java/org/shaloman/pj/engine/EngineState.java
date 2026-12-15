package org.shaloman.pj.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 엔진이 날마다 이어 가는 계좌 상태입니다(설계 문서의 Portfolio).
 * 백테스트는 메모리에서 계속 쓰고, PAPER는 하루가 끝날 때마다 DB({@code aim_paper_state}, {@code aim_paper_position})에
 * 저장했다가 다음 실행 때 다시 불러옵니다. 그래서 두 방식의 결과가 같아야 합니다({@code PaperBacktestParityTest}).
 * 필드를 공개한 것은 엔진과 저장소 사이에서 값을 그대로 옮기기 위해서이며, 엔진 밖에서 임의로 바꾸면 안 됩니다.
 */
public final class EngineState {
    /** 현금(원). 매수하면 줄고 매도하면 늡니다. */
    public double cash;
    /** 보유 종목. 키는 종목코드이며, 넣은 순서를 유지해 결과가 항상 같게 합니다. */
    public final Map<String, Position> positions = new LinkedHashMap<>();
    /** 판단일 종가 뒤에 정해 다음 거래일 시가에 체결할 주문. */
    public final List<PendingOrder> pending = new ArrayList<>();
    /** 지금까지 처리한 거래일 수에서 1을 뺀 값. 첫날 처리 후 0이며, 판단일·보유 기간 계산에 씁니다. */
    public int dayIndex = -1;

    /** @param cash 시작 현금(원) */
    public EngineState(double cash) { this.cash = cash; }
}
