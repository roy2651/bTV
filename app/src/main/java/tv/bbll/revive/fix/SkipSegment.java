package tv.bbll.revive.fix;

/* JADX INFO: loaded from: classes3.dex */
public final class SkipSegment {
    @com.google.gson.annotations.SerializedName(value = "clipType", alternate = {"clip_type"})
    private String clipType;

    public SkipSegment() {}

    public SkipSegment(String type, double start, double end) {
        this.clipType = type;
        this.start = start;
        this.end = end;
    }
    private double end;
    private double start;
    private String toastText;

    public double getStart() {
        return this.start;
    }

    public double getEnd() {
        return this.end;
    }

    public String getToastText() {
        return this.toastText;
    }

    public String getClipType() {
        return this.clipType;
    }
}
