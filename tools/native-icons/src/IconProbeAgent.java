package io.terslenk.dialogui.probe;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/** Adds one frame callback to an isolated vanilla client; no Minecraft files are modified. */
public final class IconProbeAgent {
    public static void premain(String arguments, Instrumentation instrumentation) {
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                    ProtectionDomain domain, byte[] bytes) {
                var cf = ClassFile.of();
                if (name.equals("com/mojang/blaze3d/platform/Window")) {
                    return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(
                        method -> method.methodName().equalsString("createWindow"),
                        (builder, element) -> {
                            if (element instanceof InvokeInstruction call && call.name().equalsString("createWindow") &&
                                call.owner().asInternalName().equals("com/mojang/renderpearl/api/device/GpuBackend")) {
                                builder.ldc(8L).lor(); // SDL_WINDOW_HIDDEN; still create a real rendering surface.
                            }
                            builder.with(element);
                        }));
                }
                if (!name.equals("net/minecraft/client/Minecraft")) return null;
                return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString("renderFrame") &&
                        method.methodType().equalsString("(Z)V"),
                    (builder, element) -> {
                        if (element instanceof ReturnInstruction) {
                            builder.invokestatic(ClassDesc.of("io.terslenk.dialogui.probe.NativeIconProbe"),
                                "afterFrame", MethodTypeDesc.ofDescriptor("()V"));
                        }
                        builder.with(element);
                    }));
            }
        });
    }
}
