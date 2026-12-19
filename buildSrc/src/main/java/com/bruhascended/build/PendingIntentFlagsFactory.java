package com.bruhascended.build;

import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Set;

/**
 * The bundled com.klinkerapps:android-smsmms 5.2.5 library creates PendingIntents without
 * FLAG_IMMUTABLE or FLAG_MUTABLE. Apps targeting Android 12+ crash on those calls, which
 * stops every SMS and MMS from being sent. The library is unmaintained, so this rewrites
 * its PendingIntent factory calls to {@code com.bruhascended.core.sms.SafePendingIntent},
 * which adds FLAG_IMMUTABLE when no mutability flag was given.
 */
public abstract class PendingIntentFlagsFactory
        implements AsmClassVisitorFactory<InstrumentationParameters.None> {

    private static final String PENDING_INTENT = "android/app/PendingIntent";
    private static final String SHIM = "com/bruhascended/core/sms/SafePendingIntent";
    private static final String DESCRIPTOR =
            "(Landroid/content/Context;ILandroid/content/Intent;I)Landroid/app/PendingIntent;";
    private static final Set<String> FACTORIES = Set.of("getBroadcast", "getService", "getActivity");

    @Override
    public ClassVisitor createClassVisitor(ClassContext classContext, ClassVisitor next) {
        return new ClassVisitor(Opcodes.ASM9, next) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                                             String signature, String[] exceptions) {
                MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, mv) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String method,
                                                String desc, boolean isInterface) {
                        if (opcode == Opcodes.INVOKESTATIC && PENDING_INTENT.equals(owner)
                                && FACTORIES.contains(method) && DESCRIPTOR.equals(desc)) {
                            owner = SHIM;
                        }
                        super.visitMethodInsn(opcode, owner, method, desc, isInterface);
                    }
                };
            }
        };
    }

    @Override
    public boolean isInstrumentable(ClassData classData) {
        String name = classData.getClassName();
        return name.startsWith("com.klinker.")
                || name.startsWith("com.android.mms.")
                || name.startsWith("com.google.android.mms.")
                || name.startsWith("com.android.internal.net.");
    }
}
