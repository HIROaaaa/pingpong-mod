package com.whale.pingpong.net;

import com.whale.pingpong.PingPongMod;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * MC 1.21+ 跨加载器通用自定义载荷包：复用原有 (channel, PacketByteBuf) 二进制协议。
 */
public record PingPongRawPayload(Identifier channel, byte[] data) implements CustomPayload {

	public static final CustomPayload.Id<PingPongRawPayload> ID =
			new CustomPayload.Id<>(PingPongMod.id("raw_packet"));

	public static final PacketCodec<PacketByteBuf, PingPongRawPayload> CODEC =
			PacketCodec.of(
					(value, buf) -> {
						buf.writeIdentifier(value.channel());
						buf.writeByteArray(value.data());
					},
					buf -> new PingPongRawPayload(buf.readIdentifier(), buf.readByteArray(1048576))
			);

	@Override
	public Id<? extends CustomPayload> getId() {
		return ID;
	}
}
