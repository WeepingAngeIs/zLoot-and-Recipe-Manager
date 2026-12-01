package dev.anya.lootrecipe.net;

import com.google.gson.*;
import dev.anya.lootrecipe.*;
import io.netty.buffer.ByteBuf;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class ManagerNetwork {
    private static Consumer<JsonObject> clientReceiver = ignored -> {};
    private static final Map<UUID,Long> LAST_REQUEST = new HashMap<>();
    private ManagerNetwork() {}
    public static void setClientReceiver(Consumer<JsonObject> receiver){clientReceiver=receiver;}
    public static void clear(){LAST_REQUEST.clear();}
    public static void forget(UUID player){LAST_REQUEST.remove(player);}
    public record Request(String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(LootRecipeManager.ID,"request"));
        public static final StreamCodec<ByteBuf,Request> CODEC=StreamCodec.composite(ByteBufCodecs.stringUtf8(8192),Request::json,Request::new);
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Response(String json) implements CustomPacketPayload {
        public static final Type<Response> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(LootRecipeManager.ID,"response"));
        public static final StreamCodec<ByteBuf,Response> CODEC=StreamCodec.composite(ByteBufCodecs.stringUtf8(250000),Response::json,Response::new);
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public static void register(RegisterPayloadHandlersEvent event){
        var registrar=event.registrar("1").optional();
        registrar.playToServer(Request.TYPE,Request.CODEC,(payload,context)->{
            if(!(context.player() instanceof ServerPlayer player))return;
            if(!player.hasPermissions(2)) {JsonObject close=new JsonObject();close.addProperty("close",true);close.addProperty("message","Operator level 2 is required.");sendView(player,close);return;}
            long now=System.nanoTime();Long last=LAST_REQUEST.put(player.getUUID(),now);
            if(last!=null&&now-last<100000000L){JsonObject wait=JsonViews.view("Please wait","rate_limit",ManagerService.get().version());wait.addProperty("status","ready");JsonViews.line(wait,"Requests are arriving too quickly. Try again shortly.");JsonViews.action(wait,"Search items",JsonViews.request("search"),true);sendView(player,wait);return;}
            try {JsonElement json=JsonParser.parseString(payload.json());if(!json.isJsonObject())throw new IllegalArgumentException("Expected an object");sendView(player,ManagerService.get().request(player,json.getAsJsonObject()));}
            catch(RuntimeException e){player.displayClientMessage(Component.literal("Loot Manager: malformed request rejected."),true);}
        });
        registrar.playToClient(Response.TYPE,Response.CODEC,(payload,context)->{
            try {JsonElement json=JsonParser.parseString(payload.json());if(json.isJsonObject())clientReceiver.accept(json.getAsJsonObject());}
            catch(RuntimeException ignored) { /* Untrusted/malformed response never changes client state. */ }
        });
    }
    public static void sendRequest(JsonObject request){PacketDistributor.sendToServer(new Request(request.toString()));}
    public static void sendView(ServerPlayer player,JsonObject view){
        String json=view.toString();
        if(json.length()>220000){JsonObject bounded=JsonViews.view("View too large","error",ManagerService.get().version());bounded.addProperty("status","error");JsonViews.line(bounded,"This view exceeds the safe packet size. Narrow the source selection or export the full audit.");json=bounded.toString();}
        if(player.connection==null)return;
        if(!player.connection.hasChannel(Response.TYPE)){player.sendSystemMessage(Component.literal("Install Loot and Recipe Manager on this client to open its admin screen. Server rules remain active."));return;}
        PacketDistributor.sendToPlayer(player,new Response(json));
    }
}
