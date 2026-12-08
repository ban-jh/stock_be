package org.shaloman.pj.system.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RoadmapParserTest {
    private static final String SAMPLE = """
            # 개발 순서

            | 단계 | 내용 | 설계 | 개발 | 검증 | 상태 |
            |---|---|---|---|---|---|
            | 1 | 기반 | 1/1 | 0/1 | 0/0 | 완료 |
            | **3-1** | **백테스트** | **0/1** | **0/0** | **0/0** | **← 현재: 설계 검토 중** |

            ## 현재 위치
            3-1단계 설계를 검토하고 있습니다.
            다음은 수집기입니다.

            ---

            ## 1단계. 기반 설정
            설계
            - [x] DB 설계: 설계/01.md (2026-11-25)
            - [ ] 시간대 결정

            개발
            - [X] 스키마 `01.sql` (2026-12-08, 개발 DB)

            ## 3-1단계. 전략·백테스트
            설계는 설계/04-backtest.md. 이 줄은 항목이 아닙니다.

            결정·설계
            - [ ] 사용자 설계 검토 완료 ← 진행 중

            개발 (설계 13절 순서)
            - [ ] 수집기

            검증
            - [ ] 엔진 테스트

            ---

            ## 진행할 때 문서도 갱신
            - [ ] 이 항목은 단계 밖이므로 세지 않습니다
            """;

    @Test
    void 단계_소제목_항목_날짜를_읽는다() {
        Roadmap r = RoadmapParser.parse(SAMPLE, Instant.EPOCH);

        assertThat(r.stages()).extracting(Roadmap.Stage::id).containsExactly("1", "3-1");
        Roadmap.Stage first = r.stages().get(0);
        assertThat(first.title()).isEqualTo("기반 설정");
        assertThat(first.design()).isEqualTo(new Roadmap.Count(1, 2));
        assertThat(first.development()).isEqualTo(new Roadmap.Count(1, 1));
        Roadmap.Item dated = first.sections().get(0).items().get(0);
        assertThat(dated.text()).isEqualTo("DB 설계: 설계/01.md");
        assertThat(dated.doneDate()).isEqualTo(LocalDate.of(2026, 11, 25));
        // 날짜 뒤에 메모가 붙어도 날짜만 떼어 냅니다. 대문자 X도 완료로 봅니다.
        Roadmap.Item withNote = first.sections().get(1).items().get(0);
        assertThat(withNote.done()).isTrue();
        assertThat(withNote.doneDate()).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(withNote.text()).isEqualTo("스키마 `01.sql`");
    }

    @Test
    void 현재_단계와_현재_위치를_읽고_진행중_표시는_지운다() {
        Roadmap r = RoadmapParser.parse(SAMPLE, Instant.EPOCH);

        assertThat(r.currentStageId()).isEqualTo("3-1");
        assertThat(r.stages().get(1).current()).isTrue();
        assertThat(r.stages().get(0).current()).isFalse();
        assertThat(r.currentPosition()).isEqualTo("3-1단계 설계를 검토하고 있습니다. 다음은 수집기입니다.");

        Roadmap.Stage backtest = r.stages().get(1);
        assertThat(backtest.sections()).extracting(Roadmap.Section::kind)
                .containsExactly("DESIGN", "DEVELOPMENT", "VERIFICATION");
        assertThat(backtest.sections().get(1).title()).isEqualTo("개발");
        assertThat(backtest.sections().get(0).items().get(0).text()).isEqualTo("사용자 설계 검토 완료");
    }

    @Test
    void 단계_밖의_체크박스는_세지_않는다() {
        Roadmap r = RoadmapParser.parse(SAMPLE, Instant.EPOCH);
        assertThat(r.total()).isEqualTo(new Roadmap.Count(2, 6));
    }

    /** 실제 로드맵 문서가 파서가 읽을 수 있는 형식을 지키는지 확인합니다. 문서 형식을 바꾸면 이 테스트가 알려 줍니다. */
    @Test
    void 실제_로드맵_문서를_읽을_수_있다() throws Exception {
        Path doc = Path.of("docs/03-roadmap.md");
        Roadmap r = RoadmapParser.parse(Files.readString(doc, StandardCharsets.UTF_8), Instant.EPOCH);

        assertThat(r.stages()).hasSizeGreaterThanOrEqualTo(11);
        assertThat(r.stages()).extracting(Roadmap.Stage::id).contains("1", "3-1", "10");
        assertThat(r.currentStageId()).isNotNull();
        assertThat(r.stages()).filteredOn(Roadmap.Stage::current).hasSize(1);
        assertThat(r.total().total()).isGreaterThan(100);
        assertThat(r.stages()).allSatisfy(s -> assertThat(s.sections()).isNotEmpty());
    }
}
