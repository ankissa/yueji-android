package io.github.ankissa.yueji;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** The same monitor serializes WebView changes and background receipts, including stale checks. */
abstract class LedgerTransactions {
    abstract boolean allowed(String source);
    abstract String readFile() throws IOException;
    abstract void writeFile(byte[] bytes) throws IOException;

    private AutoBook read() throws Exception { return new AutoBook(readFile()); }
    void write(AutoBook b) throws Exception {
        b.local.put("revision",AutoBook.newId());
        byte[] bytes=b.book.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>8*1024*1024) throw new IOException("size");
        writeFile(bytes);
    }
    synchronized String rawForPreview() throws IOException { return readFile(); }
    synchronized boolean confirmPreview(AutoBook reviewed,String revision) throws Exception {
        if(!revision.equals(read().local.optString("revision","initial")))return false;
        write(reviewed);
        return true;
    }
    synchronized String snapshot() {
        try {
            AutoBook b=read();
            return b.snapshot(b.local.optString("revision","initial")).toString();
        } catch(Exception e) { return "error"; }
    }
    synchronized String change(String raw,String revision) {
        try {
            AutoBook b=read();
            if(!revision.equals(b.local.optString("revision","initial"))) return "stale";
            JSONObject cmd=new JSONObject(raw);
            b.change(cmd,System.currentTimeMillis());
            write(b);
            try { afterChange(cmd.optString("op"),cmd.optString("id")); }
            catch(RuntimeException ignored) { /* Notification errors cannot undo a committed change. */ }
            return "ok";
        } catch(Exception e) { return "error"; }
    }
    void afterChange(String op,String id) {}
    void afterReceipt(ReceiptResult result) {}
    synchronized String record(Payment p) throws Exception {
        if(!allowed(p.source)) return "";
        AutoBook b=read();
        ReceiptResult result=b.accept(p,System.currentTimeMillis());
        if(result.event==ReceiptResult.Event.DUPLICATE) return "";
        write(b);
        try { afterReceipt(result); }
        catch(RuntimeException ignored) { /* The saved ledger remains authoritative. */ }
        return result.status();
    }
    static String demo() {
        try {
            AutoBook demo=new AutoBook("");
            long t=System.currentTimeMillis();
            demo.accept(Payment.parse("wxPage","支付成功\n¥28.00\n商户：校园超市",t,"a"),t);
            demo.accept(Payment.parse("cmb","招商银行 尾号1234 微信支付 消费人民币28.00元 商户：校园超市",t,"b"),t);
            demo.accept(Payment.parse("wx","微信支付凭证\n支付金额：28.00元\n商户：校园超市",t,"c"),t);
            demo.accept(Payment.parse("cmbWx","招商银行 尾号1234 微信支付 消费28.00元",t,"d"),t);
            JSONObject row=demo.rows.getJSONObject(0);
            if(demo.rows.length()!=1 || row.getLong("amount")!=2800 || row.getJSONObject("auto").getJSONArray("sources").length()!=4)
                return "模拟未通过";
            return "4 条提醒合并为 1 笔 · 校园超市 ¥28.00 · 微信支付 / 招商银行";
        } catch(Exception e) { return "模拟未通过"; }
    }
}
