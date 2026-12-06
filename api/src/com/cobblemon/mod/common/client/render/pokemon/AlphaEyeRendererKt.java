@file:SourceDebugExtension(["SMAP\nAlphaEyeRenderer.kt\nKotlin\n*S Kotlin\n*F\n+ 1 AlphaEyeRenderer.kt\ncom/cobblemon/mod/common/client/render/pokemon/AlphaEyeRendererKt\n+ 2 _Collections.kt\nkotlin/collections/CollectionsKt___CollectionsKt\n+ 3 Maps.kt\nkotlin/collections/MapsKt__MapsKt\n*L\n1#1,302:1\n774#2:303\n865#2,2:304\n774#2:313\n865#2,2:314\n382#3,7:306\n536#3:316\n521#3,6:317\n*S KotlinDebug\n*F\n+ 1 AlphaEyeRenderer.kt\ncom/cobblemon/mod/common/client/render/pokemon/AlphaEyeRendererKt\n*L\n51#1:303\n51#1:304,2\n90#1:313\n90#1:314,2\n65#1:306,7\n260#1:316\n260#1:317,6\n*E\n"])

package com.cobblemon.mod.common.client.render.pokemon

import com.cobblemon.mod.common.api.entity.PokemonSideDelegate
import com.cobblemon.mod.common.client.entity.PokemonClientDelegate
import com.cobblemon.mod.common.client.render.MatrixWrapper
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.util.Vec3ExtensionsKt
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import java.util.ArrayList
import java.util.LinkedHashMap
import java.util.Locale
import java.util.Map.Entry
import kotlin.jvm.internal.SourceDebugExtension
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Vector3f

private const val TARGET_DIMENSION_SIZE_FOR_RENDERING: Float = 3.0F
private const val TRAIL_MAX_WIDTH: Float = 0.1F
private const val BLOOM_RADIUS: Float = 0.35F
private const val TRAIL_MAX_ALPHA: Float = 0.6F
private final val TRAIL_COLOR: Vector3f = new Vector3f(0.7F, 0.0F, 0.0F)
private const val TRAIL_DURATION_MS: Int = 400

public fun updateEyeTrail(
   aspects: Set<String>,
   locatorStates: Map<String, MatrixWrapper>,
   entityPos: Vec3,
   trailPositions: MutableMap<String, ArrayDeque<Pair<Vec3, Long>>>
) {
   var `$this$filter$iv`: java.lang.Iterable = locatorStates.keySet();
   var pos: java.util.Collection = new ArrayList();

   for (Object element$iv$iv : $this$filter$iv) {
      var var10000: java.lang.String = (`element$iv$iv` as java.lang.String).toLowerCase(Locale.ROOT);
      if (StringsKt.contains$default(var10000, "eye", false, 2, null)) {
         pos.add(`element$iv$iv`);
      }
   }

   var locators: java.util.List = pos as java.util.List;
   if (aspects.contains("alpha_eyes") && !(pos as java.util.List).isEmpty()) {
      for (java.lang.String locatorName : locators) {
         var var25: MatrixWrapper = locatorStates.get(var19) as MatrixWrapper;
         if (var25 != null) {
            var var20: Vector3f = var25.getMatrix().getTranslation(new Vector3f());
            var var21: Vec3 = new Vec3(entityPos.x + (double)var20.x, entityPos.y + (double)var20.y, entityPos.z + (double)var20.z);
            var var22: Long = System.currentTimeMillis();
            var `value$iv`: Any = trailPositions.get(var19);
            if (`value$iv` == null) {
               var var24: Any = new ArrayDeque();
               trailPositions.put(var19, var24);
               var25 = (MatrixWrapper)var24;
            } else {
               var25 = (MatrixWrapper)`value$iv`;
            }

            var var23: ArrayDeque = var25 as ArrayDeque;
            (var25 as ArrayDeque).addLast(TuplesKt.to(var21, var22));

            while (!((java.util.Collection)deque).isEmpty() && now - ((java.lang.Number)((Pair)deque.first()).getSecond()).longValue() > 400L) {
               var23.removeFirst();
            }
         }
      }
   } else {
      trailPositions.clear();
   }
}

public fun renderAlphaEyeBloom(entity: PokemonEntity, partialTicks: Float, camPos: Vec3, poseStack: PoseStack, bufferSource: MultiBufferSource) {
   var var10000: PokemonSideDelegate = entity.getDelegate();
   var clientDelegate: PokemonClientDelegate = var10000 as PokemonClientDelegate;
   if ((var10000 as PokemonClientDelegate).getCurrentAspects().contains("alpha_eyes")) {
      var entityPos: Vec3 = entity.getPosition(partialTicks);
      var locatorStates: java.util.Map = clientDelegate.getLocatorStates();
      var locatorName: java.lang.Iterable = locatorStates.keySet();
      var matrix: java.util.Collection = new ArrayList();

      for (Object element$iv$iv : $this$filter$iv) {
         var var68: java.lang.String = (toCam as java.lang.String).toLowerCase(Locale.ROOT);
         if (StringsKt.contains$default(var68, "eye", false, 2, null)) {
            matrix.add(toCam);
         }
      }

      for (java.lang.String locatorNamex : (java.util.List)destination$iv$iv) {
         var var69: MatrixWrapper = locatorStates.get(locatorNamex) as MatrixWrapper;
         if (var69 != null && clientDelegate.isLocatorVisible(locatorNamex)) {
            var var70: Vector3f = var69.getMatrix().transformDirection(new Vector3f(0.0F, 0.0F, -1.0F));
            var eyeForward: Vec3 = Vec3ExtensionsKt.toVec3d(var70);
            var var62: Matrix4f = poseStack.last().pose();
            var var71: Vector3f = var69.getMatrix().getTranslation(new Vector3f());
            var var63: Vec3 = Vec3ExtensionsKt.toVec3d(var71);
            var var65: Vec3 = camPos.subtract(entityPos.add(var63)).normalize();
            var var72: Vector3f = Minecraft.getInstance().gameRenderer.getMainCamera().getUpVector();
            var var66: Vec3 = Vec3ExtensionsKt.toVec3d(var72);
            var var67: Vec3 = var66.cross(var65).normalize();
            var offAngleModQuad: Double = Math.pow(Math.clamp(eyeForward.dot(var65) + 0.5, 0.0, 1.0), (double)2);
            var offAngleModLinear: Double = Math.clamp(eyeForward.dot(var65) + 0.5, 0.0, 1.0);
            var radius: Double = (double)0.35F * offAngleModQuad * (double)getHitboxScaling(entity);
            var bloomCenter: Vec3 = var63.add(var65.scale(0.1 * offAngleModLinear));
            var centerAlpha: Float = 1.0F;
            var segments: Int = 12;
            var angleStep: Double = (Math.PI * 2) / (double)12;
            var r: Float = TRAIL_COLOR.x;
            var g: Float = TRAIL_COLOR.y;
            var b: Float = TRAIL_COLOR.z;
            var rings: Int = 5;
            var consumer: VertexConsumer = bufferSource.getBuffer(RenderType.dragonRays());

            for (int ring = 0; ring < rings; ring++) {
               var t0: Float = (float)ring / (float)rings;
               var t1: Float = (float)(ring + 1) / (float)rings;
               var r0: Double = radius * (double)t0;
               var r1: Double = radius * (double)t1;
               var a0: Float = centerAlpha * (float)Math.sqrt((double)(1.0F - t0));
               var a1: Float = centerAlpha * (float)Math.sqrt((double)(1.0F - t1));

               for (int i = 0; i < segments; i++) {
                  var ang0: Double = angleStep * (double)i;
                  var ang1: Double = angleStep * (double)(i + 1);
                  var noise: Float = 0.95F + 0.05F * (float)Math.sin((double)System.currentTimeMillis() * 0.003 + ang0 * 2.0 * (double)432151);
                  var a0x: Float = centerAlpha * (float)Math.pow((double)(1.0F - t0), (double)2);
                  var a1x: Float = centerAlpha * (float)Math.pow((double)(1.0F - t1), (double)2);
                  var dir0: Vec3 = var67.scale(Math.cos(ang0)).add(var66.scale(Math.sin(ang0)));
                  var dir1: Vec3 = var67.scale(Math.cos(ang1)).add(var66.scale(Math.sin(ang1)));
                  var p00: Vec3 = bloomCenter.add(dir0.scale(r0));
                  var p01: Vec3 = bloomCenter.add(dir1.scale(r0));
                  var p10: Vec3 = bloomCenter.add(dir0.scale(r1));
                  var p11: Vec3 = bloomCenter.add(dir1.scale(r1));
                  consumer.addVertex(var62, (float)p00.x, (float)p00.y, (float)p00.z).setColor(r, g, b, a0x);
                  consumer.addVertex(var62, (float)p10.x, (float)p10.y, (float)p10.z).setColor(r, g, b, a1x);
                  consumer.addVertex(var62, (float)p11.x, (float)p11.y, (float)p11.z).setColor(r, g, b, a1x);
                  consumer.addVertex(var62, (float)p00.x, (float)p00.y, (float)p00.z).setColor(r, g, b, a0x);
                  consumer.addVertex(var62, (float)p11.x, (float)p11.y, (float)p11.z).setColor(r, g, b, a1x);
                  consumer.addVertex(var62, (float)p01.x, (float)p01.y, (float)p01.z).setColor(r, g, b, a0x);
               }
            }
         }
      }
   }
}

public fun renderEyeTrail(
   positions: ArrayDeque<Pair<Vec3, Long>>,
   partialTicks: Float,
   entity: PokemonEntity,
   camPos: Vec3,
   poseStack: PoseStack,
   bufferSource: MultiBufferSource
) {
   if (positions.size() >= 2) {
      var consumer: VertexConsumer = bufferSource.getBuffer(RenderType.lightning());
      var entityPos: Vec3 = entity.getPosition(partialTicks);
      var matrix: Matrix4f = poseStack.last().pose();
      var n: Int = positions.size();
      var targetSize: Float = 0.1F * getHitboxScaling(entity);
      var i: Int = 0;

      for (int var12 = n - 1; i < var12; i++) {
         var curr: Vec3 = (positions.get(i) as Pair).getFirst() as Vec3;
         var next: Vec3 = (positions.get(i + 1) as Pair).getFirst() as Vec3;
         var tCurr: Float = (float)i / (float)(n - 1);
         var tNext: Float = (float)(i + 1) / (float)(n - 1);
         var wCurr: Float = targetSize * tCurr;
         var wNext: Float = targetSize * tNext;
         var aCurr: Float = 0.6F * tCurr;
         var aNext: Float = 0.6F * tNext;
         var localCurr: Vec3 = curr.subtract(entityPos);
         var localNext: Vec3 = next.subtract(entityPos);
         var perp: Vec3 = next.subtract(curr).normalize().cross(camPos.subtract(curr).normalize()).normalize();
         var px: Float = (float)perp.x;
         var py: Float = (float)perp.y;
         var pz: Float = (float)perp.z;
         var r: Float = TRAIL_COLOR.x;
         var g: Float = TRAIL_COLOR.y;
         var b: Float = TRAIL_COLOR.z;
         consumer.addVertex(
               matrix, (float)(localCurr.x - (double)(px * wCurr)), (float)(localCurr.y - (double)(py * wCurr)), (float)(localCurr.z - (double)(pz * wCurr))
            )
            .setColor(r, g, b, aCurr);
         consumer.addVertex(
               matrix, (float)(localCurr.x + (double)(px * wCurr)), (float)(localCurr.y + (double)(py * wCurr)), (float)(localCurr.z + (double)(pz * wCurr))
            )
            .setColor(r, g, b, aCurr);
         consumer.addVertex(
               matrix, (float)(localNext.x + (double)(px * wNext)), (float)(localNext.y + (double)(py * wNext)), (float)(localNext.z + (double)(pz * wNext))
            )
            .setColor(r, g, b, aNext);
         consumer.addVertex(
               matrix, (float)(localNext.x - (double)(px * wNext)), (float)(localNext.y - (double)(py * wNext)), (float)(localNext.z - (double)(pz * wNext))
            )
            .setColor(r, g, b, aNext);
      }
   }
}

public fun doAlphaEyeRendering(entity: PokemonEntity, partialTicks: Float, poseStack: PoseStack, bufferSource: MultiBufferSource) {
   var var10000: PokemonSideDelegate = entity.getDelegate();
   var clientDelegate: PokemonClientDelegate = var10000 as PokemonClientDelegate;
   var camPos: Vec3 = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
   var `$this$filter$iv`: java.util.Map = clientDelegate.getLocatorStates();
   var `destination$iv$iv`: java.util.Map = new LinkedHashMap();

   for (Entry element$iv$iv : $this$filter$iv.entrySet()) {
      if (clientDelegate.isLocatorVisible(`element$iv$iv`.getKey() as java.lang.String)) {
         `destination$iv$iv`.put(`element$iv$iv`.getKey(), `element$iv$iv`.getValue());
      }
   }

   var var18: java.util.Set = clientDelegate.getCurrentAspects();
   var var10002: Vec3 = entity.getPosition(partialTicks);
   updateEyeTrail(var18, `destination$iv$iv`, var10002, clientDelegate.getEyeTrailPositions());
   renderAlphaEyeBloom(entity, partialTicks, camPos, poseStack, bufferSource);
   if (!clientDelegate.getEyeTrailPositions().isEmpty()) {
      var var17: java.util.Iterator = clientDelegate.getEyeTrailPositions().entrySet().iterator();

      while (var17.hasNext()) {
         renderEyeTrail((var17.next() as Entry).getValue() as ArrayDeque<Pair<Vec3, java.lang.Long>>, partialTicks, entity, camPos, poseStack, bufferSource);
      }
   }
}

public fun getHitboxScaling(entity: PokemonEntity): Float {
   var form: FormData = entity.getPokemon().getForm();
   var hitbox: EntityDimensions = form.getHitbox();
   return (float)Math.sqrt((double)(Math.max(hitbox.width(), hitbox.height()) * form.getBaseScale() * entity.getPokemon().getEffectiveScale() / 3.0F));
}

