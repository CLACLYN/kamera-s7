import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Metody domyślne i statyczne w interfejsach zna dopiero Android 7. Przenosi je do zwykłych klas. Użycie: Interfejsy wyjscie.jar wejscie.jar... */
public class Interfejsy {
    static final Map<String, ClassNode> klasy = new LinkedHashMap<>();
    static boolean itf(ClassNode c) { return (c.access & Opcodes.ACC_INTERFACE) != 0; }
    static boolean cialo(MethodNode m) { return (m.access & Opcodes.ACC_ABSTRACT) == 0 && !m.name.equals("<clinit>"); }
    static String desc(String o, String d) { return "(L" + o + ";" + d.substring(1); }

    /** Wszystkie interfejsy klasy, od najbliższych. */
    static void zbierz(ClassNode c, LinkedHashSet<ClassNode> w) { for (String i : c.interfaces) { ClassNode n = klasy.get(i); if (n != null) { w.add(n); zbierz(n, w); } } }
    static boolean maWKlasie(ClassNode c, String klucz) {
        for (; c != null; c = klasy.get(c.superName)) for (MethodNode m : c.methods) if ((m.name + m.desc).equals(klucz)) return true;
        return false;
    }

    public static void main(String[] a) throws Exception {
        for (int i = 1; i < a.length; i++) try (ZipFile z = new ZipFile(a[i])) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                ZipEntry w = e.nextElement(); if (!w.getName().endsWith(".class")) continue;
                ClassNode c = new ClassNode(); new ClassReader(z.getInputStream(w).readAllBytes()).accept(c, 0); klasy.put(c.name, c);
            }
        }
        Map<String, MethodNode> domyslne = new HashMap<>();
        for (ClassNode c : klasy.values()) if (itf(c)) for (MethodNode m : c.methods) if (cialo(m) && (m.access & Opcodes.ACC_STATIC) == 0) domyslne.put(c.name + "." + m.name + m.desc, m);
        int mosty = 0;
        /* Najpierw klasy nadrzędne, żeby podklasa nie zasłoniła odziedziczonej metody. */
        List<ClassNode> kolejno = new ArrayList<>(klasy.values());
        kolejno.sort(Comparator.comparingInt(c -> { int g = 0; for (ClassNode k = c; k != null; k = klasy.get(k.superName)) g++; return g; }));
        for (ClassNode c : kolejno) {
            if (itf(c)) continue;
            LinkedHashSet<ClassNode> w = new LinkedHashSet<>(); zbierz(c, w);
            Map<String, ClassNode> wybrane = new LinkedHashMap<>();
            for (ClassNode i : w) for (MethodNode m : i.methods) if (cialo(m) && (m.access & Opcodes.ACC_STATIC) == 0) {
                ClassNode stary = wybrane.get(m.name + m.desc);
                if (stary != null) { LinkedHashSet<ClassNode> n = new LinkedHashSet<>(); zbierz(i, n); if (!n.contains(stary)) continue; }
                wybrane.put(m.name + m.desc, i);
            }
            for (Map.Entry<String, ClassNode> d : wybrane.entrySet()) {
                if (maWKlasie(c, d.getKey())) continue;
                String o = d.getValue().name; MethodNode m = domyslne.get(o + "." + d.getKey());
                MethodNode n = new MethodNode(Opcodes.ACC_PUBLIC, m.name, m.desc, null, null);
                n.visitVarInsn(Opcodes.ALOAD, 0); int p = 1;
                for (Type t : Type.getArgumentTypes(m.desc)) { n.visitVarInsn(t.getOpcode(Opcodes.ILOAD), p); p += t.getSize(); }
                n.visitMethodInsn(Opcodes.INVOKESTATIC, o + "$$D", m.name, desc(o, m.desc), false);
                n.visitInsn(Type.getReturnType(m.desc).getOpcode(Opcodes.IRETURN)); n.visitMaxs(Math.max(p, 2), p);
                c.methods.add(n); mosty++;
            }
        }
        List<ClassNode> nowe = new ArrayList<>();
        for (ClassNode c : klasy.values()) {
            if (!itf(c)) continue;
            ClassNode n = new ClassNode(); n.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, c.name + "$$D", null, "java/lang/Object", null);
            for (MethodNode m : new ArrayList<>(c.methods)) {
                if (!cialo(m)) continue;
                boolean st = (m.access & Opcodes.ACC_STATIC) != 0;
                MethodNode k = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, m.name, st ? m.desc : desc(c.name, m.desc), null, m.exceptions.toArray(new String[0]));
                m.localVariables = null; m.visibleLocalVariableAnnotations = null; m.accept(new MethodVisitor(Opcodes.ASM9, k) {
                    @Override public AnnotationVisitor visitAnnotation(String d, boolean v) { return null; }
                    @Override public AnnotationVisitor visitParameterAnnotation(int i, String d, boolean v) { return null; }
                    @Override public void visitAnnotableParameterCount(int i, boolean v) { }
                });
                k.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
                n.methods.add(k);
                if (st) c.methods.remove(m);
                else { m.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT; m.instructions.clear(); m.tryCatchBlocks.clear(); m.maxLocals = m.maxStack = 0; }
            }
            if (!n.methods.isEmpty()) nowe.add(n);
        }
        for (ClassNode n : nowe) klasy.put(n.name, n);
        for (ClassNode c : klasy.values()) for (MethodNode m : c.methods) for (AbstractInsnNode i : m.instructions.toArray()) {
            if (i instanceof InvokeDynamicInsnNode) throw new IllegalStateException("lambda w " + c.name);
            if (!(i instanceof MethodInsnNode)) continue;
            MethodInsnNode x = (MethodInsnNode) i;
            if (!x.itf || (x.getOpcode() != Opcodes.INVOKESTATIC && x.getOpcode() != Opcodes.INVOKESPECIAL)) continue;
            if (!klasy.containsKey(x.owner + "$$D")) throw new IllegalStateException("Nieznany interfejs " + x.owner + "." + x.name + " w " + c.name);
            if (x.getOpcode() == Opcodes.INVOKESPECIAL) x.desc = desc(x.owner, x.desc);
            x.setOpcode(Opcodes.INVOKESTATIC); x.owner += "$$D"; x.itf = false;
        }
        try (ZipOutputStream o = new ZipOutputStream(new FileOutputStream(a[0]))) {
            for (ClassNode c : klasy.values()) { ClassWriter w = new ClassWriter(0); c.accept(w); o.putNextEntry(new ZipEntry(c.name + ".class")); o.write(w.toByteArray()); }
        }
        System.out.println("Interfejsy przeniesione: " + nowe.size() + ", mosty: " + mosty);
    }
}
