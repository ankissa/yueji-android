package io.github.ankissa.yueji;

import java.math.BigDecimal;
import org.json.JSONObject;

/** Only normalized fields needed for local feedback. Never include raw text or card details. */
final class ReceiptResult {
    enum Event { NEW, ENRICHED, PROMOTED, IGNORED, DUPLICATE }
    enum Delivery { SHOW, UPDATE, CANCEL, NONE }
    final Event event;
    final boolean pending,income;
    final String uid,merchant,source,category;
    final long amount;

    ReceiptResult(Event event,JSONObject group,JSONObject row) {
        this.event=event;
        pending=group.has("reason");
        income=row!=null&&"in".equals(row.optString("kind"));
        uid=group.optString("uid");
        merchant=group.optString("merchant");
        String channel=group.optString("channel");
        source=channel.isEmpty()?group.optString("bank"):channel;
        category=row==null?"":row.optString("cat");
        amount=row==null?group.optLong("amount"):row.optLong("amount");
    }
    String status() {
        if(event==Event.IGNORED) return "已忽略关联提醒";
        if(event==Event.ENRICHED) return "合并提醒";
        return pending?"待确认":"自动入账";
    }
    Delivery delivery(boolean recordedOn,boolean pendingOn,boolean active) {
        if(event==Event.DUPLICATE || event==Event.IGNORED) return Delivery.NONE;
        if(!(pending?pendingOn:recordedOn))
            return active && event==Event.PROMOTED?Delivery.CANCEL:Delivery.NONE;
        if(event==Event.NEW) return Delivery.SHOW;
        if(active) return Delivery.UPDATE;
        // A dismissed reminder must stay dismissed. If only recorded alerts are enabled,
        // promotion is the first time this transaction is eligible.
        return event==Event.PROMOTED && !pendingOn?Delivery.SHOW:Delivery.NONE;
    }
    String title() { return pending?"待确认":"已记录"; }
    String summary() {
        String name=!merchant.isEmpty()?merchant:!source.isEmpty()?source:"交易";
        String money=amount>0?(pending?"¥":income?"+¥":"−¥")+BigDecimal.valueOf(amount,2).toPlainString():"金额待填";
        return name+"　"+money;
    }
    String detail() {
        if(pending) return "暂未计入收支，点击核对账单";
        return category+(source.isEmpty() || merchant.isEmpty()?"":" · "+source);
    }
}
