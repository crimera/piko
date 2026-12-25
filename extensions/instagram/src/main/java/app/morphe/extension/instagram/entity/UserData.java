/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.entity;

import com.instagram.common.session.UserSession;
import com.instagram.common.typedurl.ImageUrl;

public class UserData extends Entity {
    public UserData(Object obj) {
        super(obj);
    }

    public Boolean isVerified() throws Exception {
        return (Boolean) modelValue("is_verified");
    }

    public String getUsername() throws Exception {
        return (String) modelValue("username");
    }

    public String getFullName() throws Exception {
        String name = (String) modelValue("full_name");
        if(name!=null && !name.isEmpty() && name.length()>0){
            return name;
        }
        // Some users don't have fullname, but only username.
        return this.getUsername();
    }

    public String getBio() throws Exception {
        return (String) modelValue("biography");
    }

    public String getProfilePictureUrl() throws Exception {
        Object profilePicObject = modelValue("hd_profile_pic_url_info");
        if(profilePicObject!=null){
            Entity profilePicEntity = new Entity(profilePicObject);
            return (String) profilePicEntity.getMethod("getUrl");
        }
        return "";
    }

    public String refreshProfilePictureUrl(UserSession session) throws Exception {
        String userId = getUserId();
        if (session == null || userId == null || userId.isEmpty()) return null;
        Object result = fetchProfileUser(session, userId);
        if (result == null) return null;
        UserData refreshed = new UserData(result);
        return userId.equals(refreshed.getUserId()) ? refreshed.getProfilePictureUrl() : null;
    }

    private Object fetchProfileUser(UserSession session, String userId) {
        // Replaced with Instagram's synchronous profile request. Called on the image worker.
        return null;
    }

    /** Waits for the response. */
    public static UserData fetchByUsername(UserSession session, String username) throws Exception {
        return new UserData(fetchProfileUserByUsername(session, username));
    }

    private static Object fetchProfileUserByUsername(UserSession session, String username) {
        // Replaced with a copy of the same request that takes a username.
        return null;
    }

    public ImageUrl getLowResProfilePicture() throws Exception {
        String url = (String) modelValue("profile_pic_url");
        if (url == null || url.isEmpty()) return null;
        return (ImageUrl) construct("com.instagram.common.typedurl.SimpleImageUrl",
                new Class<?>[]{String.class}, url).getObject();
    }

    /** The public permalink of this profile: what "share" and "copy link" both hand out. */
    public String getProfileLink() throws Exception {
        return "https://www.instagram.com/" + getUsername() + "/";
    }

    public String getUserId() throws Exception {
        return (String) modelValue("id");
    }

    public UserFriendshipStatus getUserFriendshipStatus() throws Exception {
        return new UserFriendshipStatus(modelValue("friendship_status"));
    }

}
