package com.example;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.mojang.math.Transformation;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

// Our own black hole: a dark core, a spinning glowing accretion disk,
// a light ring around the core, and debris that spirals in and is consumed.
public final class BlackHole {

	private static final double CORE_RADIUS = 3.0;
	private static final double DISK_INNER = 4.5;
	private static final double DISK_OUTER = 12.0;
	private static final double PULL = 0.9;          // strength of the pull toward the center
	private static final int LIFETIME = 30 * 20;     // 30 seconds
	private static final int DEBRIS_EVERY = 2;       // ticks between new debris

	private static class Debris {
		double x, y, z, vx, vy, vz;
		Debris(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
	}

	private static class Hole {
		final ServerLevel level;
		final Vec3 center;
		final List<Display.ItemDisplay> displays = new ArrayList<>();
		final List<Debris> debris = new ArrayList<>();
		final RandomSource random;
		int age = 0;

		Hole(ServerLevel level, Vec3 center) {
			this.level = level;
			this.center = center;
			this.random = level.getRandom();
		}
	}

	private static final List<Hole> ACTIVE = new ArrayList<>();

	private BlackHole() {}

	public static void spawn(ServerLevel level, Vec3 center) {
		Hole h = new Hole(level, center);

		// Dark core: a black sphere of radius 3 blocks (the model is 2 blocks across at scale 1)
		Display.ItemDisplay core = makeDisplay(level, ExampleMod.BH_SPHERE);
		core.setPos(center.x, center.y, center.z);
		core.setTransformation(new Transformation(
				new Vector3f(0, 0, 0), new Quaternionf(),
				new Vector3f((float) CORE_RADIUS * 2f, (float) CORE_RADIUS * 2f, (float) CORE_RADIUS * 2f),
				new Quaternionf()));
		level.addFreshEntity(core);
		h.displays.add(core);

		// Light ring: a flat glowing ring that always faces the player
		Display.ItemDisplay ring = makeDisplay(level, ExampleMod.BH_RING);
		ring.setBillboardConstraints(Display.BillboardConstraints.CENTER);
		ring.setPos(center.x, center.y, center.z);
		ring.setTransformation(new Transformation(
				new Vector3f(0, 0, 0), new Quaternionf(),
				new Vector3f(28f, 28f, 1f), new Quaternionf()));
		level.addFreshEntity(ring);
		h.displays.add(ring);

		ACTIVE.add(h);
		level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 3.0f, 0.5f);
	}

	private static Display.ItemDisplay makeDisplay(ServerLevel level, net.minecraft.world.item.Item item) {
		Display.ItemDisplay d = new Display.ItemDisplay(displayType("item_display"), level);
		d.setItemStack(new ItemStack(item));
		d.setBillboardConstraints(Display.BillboardConstraints.FIXED);
		return d;
	}

	@SuppressWarnings("unchecked")
	private static <T extends Display> EntityType<T> displayType(String name) {
		return (EntityType<T>) BuiltInRegistries.ENTITY_TYPE.getValue(
				Identifier.fromNamespaceAndPath("minecraft", name));
	}

	public static void tick(MinecraftServer server) {
		Iterator<Hole> it = ACTIVE.iterator();
		while (it.hasNext()) {
			Hole h = it.next();
			h.age++;

			disk(h);
			spawnDebris(h);
			pullDebris(h);

			if (h.age >= LIFETIME) {
				for (Display.ItemDisplay d : h.displays) d.discard();
				it.remove();
			}
		}
	}

	// Spinning accretion disk: inner particles are faster and hotter (white/yellow), outer are orange
	private static void disk(Hole h) {
		RandomSource r = h.random;
		for (int i = 0; i < 24; i++) {
			double rad = DISK_INNER + r.nextDouble() * (DISK_OUTER - DISK_INNER);
			double speed = 0.12 / Math.sqrt(rad);
			double ang = h.age * speed + r.nextDouble() * Math.PI * 2.0;
			double x = h.center.x + Math.cos(ang) * rad;
			double z = h.center.z + Math.sin(ang) * rad;
			double y = h.center.y + (r.nextDouble() - 0.5) * 0.4;
			double t = (rad - DISK_INNER) / (DISK_OUTER - DISK_INNER);
			int color = t < 0.4 ? 0xFFF2B3 : (t < 0.75 ? 0xFF8A2A : 0xB8360C);
			h.level.sendParticles(new DustParticleOptions(color, 1.3f), x, y, z, 1, 0, 0, 0, 0);
		}
	}

	// New debris appears far out and starts drifting toward the center
	private static void spawnDebris(Hole h) {
		if (h.age % DEBRIS_EVERY != 0) return;
		RandomSource r = h.random;
		double ang = r.nextDouble() * Math.PI * 2.0;
		double rad = 18.0 + r.nextDouble() * 6.0;
		Debris d = new Debris(
				h.center.x + Math.cos(ang) * rad,
				h.center.y + (r.nextDouble() - 0.5) * 6.0,
				h.center.z + Math.sin(ang) * rad);
		h.debris.add(d);
	}

	// Each debris piece accelerates toward the center; when it gets close, it is consumed with a flash
	private static void pullDebris(Hole h) {
		Iterator<Debris> it = h.debris.iterator();
		while (it.hasNext()) {
			Debris d = it.next();
			double dx = h.center.x - d.x;
			double dy = h.center.y - d.y;
			double dz = h.center.z - d.z;
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);

			if (dist < CORE_RADIUS + 1.0) {
				h.level.sendParticles(ParticleTypes.EXPLOSION, d.x, d.y, d.z, 1, 0, 0, 0, 0);
				h.level.sendParticles(ParticleTypes.END_ROD, d.x, d.y, d.z, 4, 0.2, 0.2, 0.2, 0.05);
				it.remove();
				continue;
			}

			double accel = PULL / (dist * 0.25 + 1.0);
			d.vx += dx / dist * accel;
			d.vy += dy / dist * accel;
			d.vz += dz / dist * accel;
			d.vx *= 0.995;
			d.vy *= 0.995;
			d.vz *= 0.995;
			d.x += d.vx;
			d.y += d.vy;
			d.z += d.vz;

			h.level.sendParticles(ParticleTypes.SMOKE, d.x, d.y, d.z, 1, 0, 0, 0, 0);
		}
	}
}
