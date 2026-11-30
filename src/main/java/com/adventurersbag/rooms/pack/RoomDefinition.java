package com.adventurersbag.rooms.pack;

import com.google.gson.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Pack identity is persistent; numeric menu IDs are only session-local. */
public record RoomDefinition(ResourceLocation id,String name,ResourceLocation structure,ResourceLocation icon,
        ResourceLocation priceItem,int priceCount,String role,boolean starter,int floorLayer,List<String> requiredMods,String description) {
    private static final Set<String> ROLES=Set.of("ordinary","base","bedroom","treasure","workshop","ae2");
    public static RoomDefinition parse(ResourceLocation id,JsonObject json){
        String name=required(json,"name");
        if(name.length()>80||name.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Room name exceeds 80 characters");
        var structure=ResourceLocation.parse(required(json,"structure"));
        var icon=ResourceLocation.parse(required(json,"icon"));
        if(id.toString().length()>256||structure.toString().length()>256||icon.toString().length()>256)throw new IllegalArgumentException("Room identifier exceeds 256 characters");
        var price=json.getAsJsonObject("price");
        var item=ResourceLocation.parse(price==null?"minecraft:emerald":required(price,"item"));
        int count=price==null?10:price.get("count").getAsBigDecimal().intValueExact();
        if(item.toString().length()>256)throw new IllegalArgumentException("Currency identifier too long");
        if(count<0||count>64)throw new IllegalArgumentException("Price count must be 0..64");
        String role=json.has("role")?json.get("role").getAsString():"ordinary";
        if(!ROLES.contains(role))throw new IllegalArgumentException("Unknown room role: "+role);
        boolean starter=json.has("starter")&&json.get("starter").getAsBoolean();
        int floor=json.has("floor_layer")?json.get("floor_layer").getAsBigDecimal().intValueExact():0;
        if(floor<0||floor>32)throw new IllegalArgumentException("floor_layer must be 0..32");
        var mods=new ArrayList<String>();
        if(json.has("required_mods"))for(var value:json.getAsJsonArray("required_mods")){
            String mod=value.getAsString();if(!mod.matches("[a-z][a-z0-9_]{1,63}"))throw new IllegalArgumentException("Invalid mod ID: "+mod);mods.add(mod);
        }
        if(role.equals("ae2")&&!mods.contains("ae2"))mods.add("ae2");
        String description=json.has("description")?json.get("description").getAsString():"";
        if(description.length()>256||mods.size()>32)throw new IllegalArgumentException("Room metadata too large");
        return new RoomDefinition(id,name,structure,icon,item,count,role,starter,floor,List.copyOf(mods),description);
    }
    private static String required(JsonObject json,String key){
        if(!json.has(key)||!json.get(key).isJsonPrimitive())throw new IllegalArgumentException("Missing "+key);
        String value=json.get(key).getAsString();if(value.isBlank())throw new IllegalArgumentException("Empty "+key);return value;
    }
    public JsonObject json(){
        var j=new JsonObject();j.addProperty("name",name);j.addProperty("structure",structure.toString());j.addProperty("icon",icon.toString());
        var price=new JsonObject();price.addProperty("item",priceItem.toString());price.addProperty("count",priceCount);j.add("price",price);
        j.addProperty("role",role);j.addProperty("starter",starter);j.addProperty("floor_layer",floorLayer);
        var mods=new JsonArray();requiredMods.forEach(mods::add);j.add("required_mods",mods);j.addProperty("description",description);return j;
    }
}
