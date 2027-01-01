/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.entity;

import java.util.List;

public class ReelResponseItem extends Entity {
    private final Object obj;

    public ReelResponseItem(Object obj) {

        super(obj);
        this.obj = obj;

    }

    public String getReelType() throws Exception {
        Enum reelTypeEnum = (Enum) super.getMethod("methodName");
        return reelTypeEnum.toString();
    }

    public UserData getUserData() throws Exception {
        Object userDataObject = super.getMethod("methodName");
        if(userDataObject!=null){
            return new UserData(userDataObject);
        }
        return null;
    }

    public int getMediaCount() throws Exception {
        return (Integer) super.getMethod("methodName");
    }

    public Long getLatestReelMedia() throws Exception {
        return (Long) super.getMethod("methodName");
    }

    /** In seconds. */
    public Long getExpiringAt() throws Exception {
        return (Long) super.getMethod("methodName");
    }

    public List<String> getMediaIds() throws Exception {
        return (List<String>) super.getMethod("methodName");
    }

    /** The time of the newest story that the user has seen, in seconds. */
    public Integer getSeen() throws Exception {
        return (Integer) super.getMethod("methodName");
    }

    public boolean hasBestiesMedia() throws Exception {
        return Boolean.TRUE.equals(super.getMethod("methodName"));
    }


}