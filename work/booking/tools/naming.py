"""截图文件名规则：只放账号编号、日期、时段、场地，不放姓名或学号。"""
import re

_COURT = re.compile(r"^(\d+)号羽毛球场地$")


def court_label(place):
    """'01号羽毛球场地' -> '01号场'；认不出的场地原样保留。"""
    m = _COURT.match(place or "")
    if m:
        return m.group(1) + "号场"
    return (place or "").replace("羽毛球场地", "场")


def shot_filename(account, start, place):
    """account 形如 '账号1'，start 是 datetime。"""
    return "%s-%s-%s-%s.png" % (
        account,
        start.strftime("%m%d"),
        start.strftime("%H%M"),
        court_label(place),
    )
