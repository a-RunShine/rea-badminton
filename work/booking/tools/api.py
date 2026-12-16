"""订单详情的只读访问，供 tools 下的脚本共用。"""
import datetime

import grab


def fmt(ms):
    return datetime.datetime.fromtimestamp(ms / 1000).strftime("%Y-%m-%d %H:%M:%S")


def hm(ms):
    return datetime.datetime.fromtimestamp(ms / 1000).strftime("%H:%M")


def mask_phone(phone):
    if not phone:
        return ""
    if len(phone) < 7:
        return phone
    return phone[:3] + "****" + phone[-4:]


def fetch_detail(acct, order_id):
    """按 orderId 查订单详情。参数名必须是 orderId，传 id 会 400。"""
    status, raw = grab.http(
        acct.token,
        "GET",
        "/business-service/orders/weChatFindOrderById",
        query={"orderId": order_id},
    )
    d = grab.jload(raw)
    if not d or not d.get("orderId"):
        raise RuntimeError(
            "%s 查订单 %s 失败：%s %s" % (acct.name, order_id, status, (raw or "")[:120])
        )
    return d
