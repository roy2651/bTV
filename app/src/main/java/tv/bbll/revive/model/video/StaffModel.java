package tv.bbll.revive.model.video;

import com.google.gson.annotations.SerializedName;
import java.io.Serializable;

/**
 * Collaborating UP主 entry from Bilibili `x/web-interface/view/detail` (`View.staff`).
 */
public final class StaffModel implements Serializable {

    @SerializedName("mid")
    private long mid;

    @SerializedName("title")
    private String title = "";

    @SerializedName("name")
    private String name = "";

    @SerializedName("face")
    private String face = "";

    @SerializedName("follower")
    private long follower;

    public final long getMid() {
        return this.mid;
    }

    public final String getTitle() {
        return this.title;
    }

    public final String getName() {
        return this.name;
    }

    public final String getFace() {
        return this.face;
    }

    public final long getFollower() {
        return this.follower;
    }

    public final void setMid(long mid) {
        this.mid = mid;
    }

    public final void setTitle(String title) {
        this.title = title != null ? title : "";
    }

    public final void setName(String name) {
        this.name = name != null ? name : "";
    }

    public final void setFace(String face) {
        this.face = face != null ? face : "";
    }

    public final void setFollower(long follower) {
        this.follower = follower;
    }
}
