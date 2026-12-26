import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Zamienia lambdy Javy 8 na zwykłe klasy, bo dx ich nie umie, a Android 7 nie zna. Użycie: Lambdy wejscie.jar wyjscie.jar */
public class Lambdy {
    public static void main(String[] a) throws Exception {
        int ile = 0;
        try (ZipFile z = new ZipFile(a[0]); ZipOutputStream o = new ZipOutputStream(new FileOutputStream(a[1]))) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                ZipEntry w = e.nextElement();
                if (!w.getName().endsWith(".class")) continue;
                byte[] b = z.getInputStream(w).readAllBytes();
                ClassNode c = new ClassNode();
                new ClassReader(b).accept(c, 0);
                Map<String, byte[]> nowe = new LinkedHashMap<>();
                for (MethodNode m : c.methods) for (AbstractInsnNode i : m.instructions.toArray()) if (i instanceof InvokeDynamicInsnNode) m.instructions.set(i, zamien(c, (InvokeDynamicInsnNode) i, nowe));
                if (!nowe.isEmpty()) { ClassWriter cw = new ClassWriter(0); c.accept(cw); b = cw.toByteArray(); ile += nowe.size(); }
                o.putNextEntry(new ZipEntry(w.getName())); o.write(b);
                for (Map.Entry<String, byte[]> n : nowe.entrySet()) { o.putNextEntry(new ZipEntry(n.getKey() + ".class")); o.write(n.getValue()); }
            }
        }
        System.out.println("Zamienione lambdy: " + ile);
    }

    static MethodInsnNode zamien(ClassNode c, InvokeDynamicInsnNode d, Map<String, byte[]> nowe) {
        if (!d.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory") || !d.bsm.getName().equals("metafactory")) throw new IllegalStateException(d.bsm.toString());
        String nazwa = c.name + "$$L" + nowe.size(), iface = Type.getReturnType(d.desc).getInternalName();
        Type sam = (Type) d.bsmArgs[0], inst = (Type) d.bsmArgs[2];
        Handle h = (Handle) d.bsmArgs[1];
        Type[] zlapane = Type.getArgumentTypes(d.desc);
        for (MethodNode m : c.methods) if (h.getOwner().equals(c.name) && m.name.equals(h.getName()) && m.desc.equals(h.getDesc())) m.access &= ~Opcodes.ACC_PRIVATE;
        c.access |= 0;
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        w.visit(Opcodes.V1_8, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC, nazwa, null, "java/lang/Object", new String[] { iface });
        for (int i = 0; i < zlapane.length; i++) w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "f" + i, zlapane[i].getDescriptor(), null, null);
        MethodVisitor f = w.visitMethod(Opcodes.ACC_STATIC, "nowa", d.desc, null, null);
        f.visitCode(); f.visitTypeInsn(Opcodes.NEW, nazwa); f.visitInsn(Opcodes.DUP);
        int p = 0; for (Type t : zlapane) { f.visitVarInsn(t.getOpcode(Opcodes.ILOAD), p); p += t.getSize(); }
        String ini = Type.getMethodDescriptor(Type.VOID_TYPE, zlapane);
        f.visitMethodInsn(Opcodes.INVOKESPECIAL, nazwa, "<init>", ini, false); f.visitInsn(Opcodes.ARETURN); f.visitMaxs(0, 0); f.visitEnd();
        MethodVisitor k = w.visitMethod(0, "<init>", ini, null, null);
        k.visitCode(); k.visitVarInsn(Opcodes.ALOAD, 0); k.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        p = 1; for (int i = 0; i < zlapane.length; i++) { k.visitVarInsn(Opcodes.ALOAD, 0); k.visitVarInsn(zlapane[i].getOpcode(Opcodes.ILOAD), p); k.visitFieldInsn(Opcodes.PUTFIELD, nazwa, "f" + i, zlapane[i].getDescriptor()); p += zlapane[i].getSize(); }
        k.visitInsn(Opcodes.RETURN); k.visitMaxs(0, 0); k.visitEnd();
        MethodVisitor m = w.visitMethod(Opcodes.ACC_PUBLIC, d.name, sam.getDescriptor(), null, null);
        m.visitCode();
        if (h.getTag() == Opcodes.H_NEWINVOKESPECIAL) { m.visitTypeInsn(Opcodes.NEW, h.getOwner()); m.visitInsn(Opcodes.DUP); }
        for (int i = 0; i < zlapane.length; i++) { m.visitVarInsn(Opcodes.ALOAD, 0); m.visitFieldInsn(Opcodes.GETFIELD, nazwa, "f" + i, zlapane[i].getDescriptor()); }
        Type[] s = sam.getArgumentTypes(), n = inst.getArgumentTypes();
        p = 1; for (int i = 0; i < s.length; i++) {
            m.visitVarInsn(s[i].getOpcode(Opcodes.ILOAD), p); p += s[i].getSize();
            if (!s[i].equals(n[i])) { if (s[i].getSort() < Type.ARRAY || n[i].getSort() < Type.ARRAY) throw new IllegalStateException("boxing"); m.visitTypeInsn(Opcodes.CHECKCAST, n[i].getInternalName()); }
        }
        int op; switch (h.getTag()) {
            case Opcodes.H_INVOKESTATIC: op = Opcodes.INVOKESTATIC; break;
            case Opcodes.H_NEWINVOKESPECIAL: op = Opcodes.INVOKESPECIAL; break;
            case Opcodes.H_INVOKEINTERFACE: op = Opcodes.INVOKEINTERFACE; break;
            default: op = Opcodes.INVOKEVIRTUAL;
        }
        m.visitMethodInsn(op, h.getOwner(), h.getName(), h.getDesc(), op == Opcodes.INVOKEINTERFACE || (op == Opcodes.INVOKESTATIC && h.isInterface()));
        Type rs = sam.getReturnType(), ri = h.getTag() == Opcodes.H_NEWINVOKESPECIAL ? Type.getObjectType(h.getOwner()) : Type.getReturnType(h.getDesc());
        if (rs == Type.VOID_TYPE) { if (ri.getSize() == 1) m.visitInsn(Opcodes.POP); else if (ri.getSize() == 2) m.visitInsn(Opcodes.POP2); }
        else if (rs.getSort() != ri.getSort() && (rs.getSort() < Type.ARRAY || ri.getSort() < Type.ARRAY)) throw new IllegalStateException("boxing " + rs + ri);
        m.visitInsn(rs.getOpcode(Opcodes.IRETURN)); m.visitMaxs(0, 0); m.visitEnd(); w.visitEnd();
        nowe.put(nazwa, w.toByteArray());
        return new MethodInsnNode(Opcodes.INVOKESTATIC, nazwa, "nowa", d.desc, false);
    }
}
