"""커버리지 숫자와 테스트가 적은 파일을 마크다운으로 출력합니다."""
import csv
import pathlib
import sys
from collections import defaultdict

MAX_FILES = 10

report = pathlib.Path(sys.argv[1])

print("### 커버리지")
if not report.exists():
    print("커버리지를 재지 못했습니다. 테스트가 실패했는지 확인해 주세요.")
    sys.exit()

totals = defaultdict(int)
classes = []
with report.open(encoding="utf-8") as file:
    for row in csv.DictReader(file):
        for key in ("LINE_MISSED", "LINE_COVERED", "BRANCH_MISSED", "BRANCH_COVERED"):
            totals[key] += int(row[key])
        classes.append((int(row["BRANCH_MISSED"]), int(row["LINE_MISSED"]), f"{row['PACKAGE']}.{row['CLASS']}"))


def percent(kind):
    covered, missed = totals[f"{kind}_COVERED"], totals[f"{kind}_MISSED"]
    return f"{covered / max(covered + missed, 1):.1%} ({covered}/{covered + missed})"


print(f"실행된 줄 {percent('LINE')}, 실행된 갈래 {percent('BRANCH')}")
print()
print("| 테스트가 적은 코드 | 실행 안 된 갈래 | 실행 안 된 줄 |")
print("|---|---|---|")
for branches, lines, name in sorted(classes, reverse=True)[:MAX_FILES]:
    if branches + lines > 0:
        print(f"| `{name.removeprefix('com.neup.server.')}` | {branches} | {lines} |")
