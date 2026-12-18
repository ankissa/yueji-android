package io.github.ankissa.yueji;

import java.util.regex.Pattern;

/** Direction depends on who accepted the transfer, not on the amount alone. */
enum WechatTransfer {
    RECEIVED, SENT, PENDING, UNKNOWN, CONFLICT;

    private static final Pattern SELF=Pattern.compile("(?:你|您|我|本人)已(?:收款|收钱|接收)|收款成功|已(?:存入|转入|入账至|收款至)(?:你的|您的|微信)?零钱");
    private static final Pattern OTHER=Pattern.compile("对方已(?:收款|收钱|接收)|已被接收");
    private static final Pattern RECEIPT=Pattern.compile("(?m)^(?:当前状态[:]?\\s*)?已(?:收款|收钱|接收)$");
    private static final Pattern WAITING=Pattern.compile("待收款|待你|等待你|待对方|等待对方|请确认收款|未收款|尚未|待接收|处理中|退回中");
    private static final Pattern FROM=Pattern.compile("转账[-一—]?(?:来自|收到)|收到来自|收到转账|转账收入");
    private static final Pattern TO=Pattern.compile("转账[-一—]?转给");

    ProbeResult.Kind chatKind(){
        if(this==SENT)return ProbeResult.Kind.CHAT_SENT;
        if(this==RECEIVED)return ProbeResult.Kind.CHAT_RECEIPT;
        return kind();
    }

    ProbeResult.Kind kind(){
        switch(this){
            case RECEIVED:return ProbeResult.Kind.RECEIPT;
            case SENT:return ProbeResult.Kind.SENT;
            case PENDING:return ProbeResult.Kind.PENDING;
            default:throw new IllegalStateException("Unresolved transfer");
        }
    }

    static WechatTransfer rightCard(boolean sent,boolean received,boolean waiting){
        if((sent?1:0)+(received?1:0)+(waiting?1:0)!=1)return UNKNOWN;
        return received?RECEIVED:sent?SENT:PENDING;
    }

    // Only transfer detail pages with structured fields reach this parser.
    static WechatTransfer detail(String text,String amount,boolean namedPayee){
        boolean plus=amount.startsWith("+"),minus=amount.startsWith("-");
        boolean self=SELF.matcher(text).find(),other=OTHER.matcher(text).find() || namedPayee;
        boolean to=TO.matcher(text).find();
        boolean from=FROM.matcher(text).find(),receipt=RECEIPT.matcher(text).find();
        boolean collected=text.contains("收款时间");
        if(WAITING.matcher(text).find()){
            if(!plus && !from && !other && !self && !receipt && text.contains("待对方收款"))return PENDING;
            return UNKNOWN;
        }
        if(((other || to) && (self || from || plus)) || (minus && (self || from)))return CONFLICT;
        if(other)return SENT;
        if(minus)return UNKNOWN;
        if(self || ((plus || from) && (receipt || collected || text.contains("交易成功"))))return RECEIVED;
        return UNKNOWN;
    }
}
