package tv.bbll.revive.model.favorite

import com.google.gson.annotations.SerializedName
import tv.bbll.revive.model.user.OwnerModel
import java.io.Serializable

/** The folder API identifies an entry by both top-level id and resource type. */
class FavoriteMediaModel : Serializable {
    @SerializedName("id") val id: Long = 0
    @SerializedName("type") val type: Int = 0
    @SerializedName("bvid") val bvid: String? = null
    @SerializedName("title") val title: String? = null
    @SerializedName("cover") val cover: String? = null
    @SerializedName("duration") val duration: Long = 0
    @SerializedName("fav_time") val favTime: Long = 0
    @SerializedName("upper") val upper: OwnerModel? = null
    @SerializedName("author_name") val authorName: String? = null
}
