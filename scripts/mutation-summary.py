"""변이 테스트 결과와 테스트가 알아채지 못한 곳을 마크다운으로 출력합니다."""
import pathlib
import sys
import xml.etree.ElementTree as ElementTree

MAX_SURVIVORS = 50
CAUGHT = {"KILLED", "TIMED_OUT", "MEMORY_ERROR", "RUN_ERROR"}

report = pathlib.Path(sys.argv[1])

print("### 변이 테스트")
if not report.exists():
    print("결과가 없습니다. 바꿀 곳이 없는 파일이거나 실행이 실패했습니다.")
    sys.exit()

mutations = ElementTree.parse(report).getroot().findall("mutation")
survivors = [mutation for mutation in mutations if mutation.get("status") not in CAUGHT]

print(f"일부러 틀리게 바꾼 {len(mutations)}곳 중 {len(mutations) - len(survivors)}곳을 테스트가 알아챔")
if survivors:
    print()
    print("| 알아채지 못한 곳 | 바꾼 내용 | 테스트가 실행했나 |")
    print("|---|---|---|")
for mutation in survivors[:MAX_SURVIVORS]:
    place = f"{mutation.findtext('sourceFile')}:{mutation.findtext('lineNumber')}"
    is_executed = "아니요" if mutation.get("status") == "NO_COVERAGE" else "예"
    description = mutation.findtext("description").replace("com/neup/server/", "")
    print(f"| `{place}` | {description} | {is_executed} |")
if len(survivors) > MAX_SURVIVORS:
    print(f"\n그 밖에 {len(survivors) - MAX_SURVIVORS}곳은 보고서 파일에 있습니다.")
