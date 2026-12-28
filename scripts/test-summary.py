"""테스트 결과 개수와 실패한 테스트 이름을 마크다운으로 출력합니다."""
import pathlib
import sys
import xml.etree.ElementTree as ElementTree

suites = [ElementTree.parse(path).getroot() for path in sorted(pathlib.Path(sys.argv[1]).glob("*.xml"))]


def count(key):
    return sum(int(suite.get(key, 0)) for suite in suites)


total, skipped, failed = count("tests"), count("skipped"), count("failures") + count("errors")

print("### 서버 테스트")
if total == 0:
    print("실행된 테스트가 없습니다. 컴파일이 실패했는지 확인해 주세요.")
    sys.exit()

print(f"전체 {total}개 중 통과 {total - skipped - failed}개, 실패 {failed}개, 건너뜀 {skipped}개")
for suite in suites:
    for case in suite.iter("testcase"):
        if case.find("failure") is not None or case.find("error") is not None:
            print(f"- 실패: `{case.get('classname')}` {case.get('name')}")
