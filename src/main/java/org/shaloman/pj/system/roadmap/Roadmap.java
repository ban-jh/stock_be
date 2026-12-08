package org.shaloman.pj.system.roadmap;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** docs/03-roadmap.md의 체크리스트를 화면에 보여 주기 위한 읽기 전용 모델입니다. */
public record Roadmap(String currentStageId, String currentPosition, Instant documentModifiedAt,
                      Count total, List<Stage> stages) {

    /** 단계 하나. kind별 합계는 설계·개발·검증 막대에 씁니다. */
    public record Stage(String id, String title, boolean current, Count design, Count development,
                        Count verification, List<Section> sections) {}

    /** 소제목(설계·개발·검증·사전 준비 등) 아래의 항목 묶음. kind는 DESIGN/DEVELOPMENT/VERIFICATION. */
    public record Section(String title, String kind, List<Item> items) {}

    /** 체크 항목. 완료 날짜가 항목 끝에 있으면 doneDate로 분리합니다. */
    public record Item(String text, boolean done, LocalDate doneDate) {}

    public record Count(int done, int total) {
        static final Count ZERO = new Count(0, 0);
        Count plus(Count o) { return new Count(done + o.done, total + o.total); }
    }
}
