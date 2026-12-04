package com.whale.ballsports.core.net;

import com.whale.ballsports.BallSportsMod;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.util.Arrays;
import java.util.Objects;

/**
 * MC 1.21+ 跨加载器通用自定义载荷包：复用原有 (channel, PacketByteBuf) 二进制协议。
 */
public final class BallSportsRawPayload implements CustomPayload {

	public static final CustomPayload.Id<BallSportsRawPayload> ID =
			new CustomPayload.Id<>(BallSportsMod.id("raw_packet"));

	public static final PacketCodec<PacketByteBuf, BallSportsRawPayload> CODEC =
			PacketCodec.of(
					(value, buf) -> {
						buf.writeIdentifier(value.channel());
						buf.writeByteArray(value.data());
					},
					buf -> new BallSportsRawPayload(buf.readIdentifier(), buf.readByteArray(1048576))
			);

	private final Identifier channel;
	private final byte[] data;

	public BallSportsRawPayload(Identifier channel, byte[] data) {
		this.channel = channel;
		this.data = data;
	}

	public Identifier channel() {
		return this.channel;
	}

	public byte[] data() {
		return this.data;
	}

	@Override
	public Id<? extends CustomPayload> getId() {
		return ID;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (!(obj instanceof BallSportsRawPayload)) {
			return false;
		}
		BallSportsRawPayload other = (BallSportsRawPayload) obj;
		return Objects.equals(this.channel, other.channel) && Arrays.equals(this.data, other.data);
	}

	@Override
	public int hashCode() {
		int h = Objects.hashCode(this.channel);
		return 31 * h + Arrays.hashCode(this.data);
	}
}
