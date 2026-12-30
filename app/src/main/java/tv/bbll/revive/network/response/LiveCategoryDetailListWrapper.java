package tv.bbll.revive.network.response;

import tv.bbll.revive.model.live.LiveRoomItem;
import java.io.Serializable;
import java.util.List;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.SerializedName;

/* JADX INFO: loaded from: classes.dex */
public final class LiveCategoryDetailListWrapper implements Serializable {

    @SerializedName("has_more")
    private JsonElement has_more;

    @SerializedName(value = "page_size", alternate = {"pageSize"})
    private int pageSize;

    @SerializedName("count")
    private long count;

    public boolean hasNextPage(int page) {
        if (list == null || list.isEmpty()) return false;
        int flag = getHas_more();
        if (flag >= 0) return flag == 1;
        int size = pageSize > 0 ? pageSize : 20;
        return count > 0 ? (long) page * size < count : list.size() >= size;
    }

    @SerializedName("list")
    private List<LiveRoomItem> list;

    public final int getHas_more() {
        if (has_more == null || !has_more.isJsonPrimitive()) return -1;
        String value = has_more.getAsString();
        if ("true".equals(value) || "1".equals(value)) return 1;
        if ("false".equals(value) || "0".equals(value)) return 0;
        return -1;
    }

    public final List<LiveRoomItem> getList() {
        return this.list;
    }

    public final void setHas_more(int i4) {
        this.has_more = new JsonPrimitive(i4);
    }

    public final void setList(List<LiveRoomItem> list) {
        this.list = list;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder("LiveCategoryDetailListWrapper(list=");
        sb.append(this.list);
        sb.append(", has_more=");
        return sb.append(this.has_more).append(')').toString();
    }
}
