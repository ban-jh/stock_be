package org.shaloman.pj.system.roadmap;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로드맵 Markdown 형식을 읽습니다. 형식 규칙은 docs/03-roadmap.md의 "체크리스트 사용 규칙"을 따릅니다.
 * <ul>
 *   <li>단계 제목: {@code ## 3-1단계. 제목}</li>
 *   <li>소제목: 줄 전체가 {@code 설계}, {@code 개발}, {@code 검증}으로 시작 ({@code 사전 준비}, {@code 결정·설계}는 설계로 셈)</li>
 *   <li>항목: {@code - [x] 내용 (YYYY-MM-DD)} 또는 {@code - [ ] 내용}</li>
 *   <li>현재 단계: 진행 요약 표에서 {@code ← 현재}가 있는 행</li>
 * </ul>
 */
public final class RoadmapParser {
    private static final Pattern STAGE = Pattern.compile("^## (\\d+(?:-\\d+)?)단계\\. (.+)$");
    private static final Pattern SECTION = Pattern.compile("^(사전 준비|결정·설계|설계|개발|검증)(?:\\s.*)?$");
    private static final Pattern ITEM = Pattern.compile("^- \\[([ xX])\\] (.+)$");
    private static final Pattern TRAILING_DATE = Pattern.compile("\\s*\\((\\d{4}-\\d{2}-\\d{2})[^)]*\\)\\s*$");
    private static final Pattern CURRENT_ROW = Pattern.compile("^\\|\\s*\\**(\\d+(?:-\\d+)?)\\**\\s*\\|.*←\\s*현재");
    private static final Pattern IN_PROGRESS_MARK = Pattern.compile("\\s*←\\s*진행 중\\s*$");

    private RoadmapParser() {}

    public static Roadmap parse(String markdown, Instant modifiedAt) {
        String[] lines = markdown.replace("\r\n", "\n").split("\n", -1);
        String currentId = null;
        StringBuilder position = new StringBuilder();
        boolean inPosition = false;
        List<StageBuilder> stages = new ArrayList<>();
        StageBuilder stage = null;
        SectionBuilder section = null;

        for (String raw : lines) {
            String line = raw.strip();
            if (currentId == null) {
                Matcher row = CURRENT_ROW.matcher(line);
                if (row.find()) currentId = row.group(1);
            }
            if (line.startsWith("## ")) {
                inPosition = line.equals("## 현재 위치");
                Matcher st = STAGE.matcher(line);
                stage = st.matches() ? new StageBuilder(st.group(1), st.group(2).strip()) : null;
                if (stage != null) stages.add(stage);
                section = null;
                continue;
            }
            if (line.equals("---")) { stage = null; section = null; inPosition = false; continue; }
            if (inPosition && !line.isEmpty()) {
                if (!position.isEmpty()) position.append(' ');
                position.append(line);
            }
            if (stage == null) continue;
            Matcher sec = SECTION.matcher(line);
            if (sec.matches() && !line.startsWith("- ")) {
                section = new SectionBuilder(line.split(" \\(")[0], kindOf(sec.group(1)));
                stage.sections.add(section);
                continue;
            }
            Matcher it = ITEM.matcher(line);
            if (it.matches() && section != null) {
                String text = IN_PROGRESS_MARK.matcher(it.group(2)).replaceFirst("");
                LocalDate date = null;
                Matcher d = TRAILING_DATE.matcher(text);
                if (d.find()) {
                    date = LocalDate.parse(d.group(1));
                    text = text.substring(0, d.start()).stripTrailing();
                }
                section.items.add(new Roadmap.Item(text, !it.group(1).equals(" "), date));
            }
        }

        List<Roadmap.Stage> result = new ArrayList<>();
        Roadmap.Count total = Roadmap.Count.ZERO;
        for (StageBuilder s : stages) {
            Roadmap.Stage built = s.build(s.id.equals(currentId));
            total = total.plus(built.design()).plus(built.development()).plus(built.verification());
            result.add(built);
        }
        return new Roadmap(currentId, position.toString(), modifiedAt, total, List.copyOf(result));
    }

    private static String kindOf(String heading) {
        return switch (heading) {
            case "개발" -> "DEVELOPMENT";
            case "검증" -> "VERIFICATION";
            default -> "DESIGN";
        };
    }

    private static final class StageBuilder {
        final String id, title;
        final List<SectionBuilder> sections = new ArrayList<>();
        StageBuilder(String id, String title) { this.id = id; this.title = title; }

        Roadmap.Stage build(boolean current) {
            List<Roadmap.Section> built = sections.stream()
                    .map(s -> new Roadmap.Section(s.title, s.kind, List.copyOf(s.items))).toList();
            return new Roadmap.Stage(id, title, current, count(built, "DESIGN"), count(built, "DEVELOPMENT"),
                    count(built, "VERIFICATION"), built);
        }

        private static Roadmap.Count count(List<Roadmap.Section> sections, String kind) {
            int done = 0, total = 0;
            for (Roadmap.Section s : sections) {
                if (!s.kind().equals(kind)) continue;
                for (Roadmap.Item i : s.items()) { total++; if (i.done()) done++; }
            }
            return new Roadmap.Count(done, total);
        }
    }

    private static final class SectionBuilder {
        final String title, kind;
        final List<Roadmap.Item> items = new ArrayList<>();
        SectionBuilder(String title, String kind) { this.title = title; this.kind = kind; }
    }
}
