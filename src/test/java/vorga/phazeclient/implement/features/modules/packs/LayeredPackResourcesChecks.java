package vorga.phazeclient.implement.features.modules.packs;

import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.resources.IoSupplier;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;

/** Active overlays must participate in every preview resource lookup and close path. */
public final class LayeredPackResourcesChecks {
    private static int checks;
    private static final Identifier SHARED=Identifier.parse("minecraft:textures/shared.png");
    private static final Identifier BASE=Identifier.parse("base:textures/only.png");
    private static final Identifier OVERLAY=Identifier.parse("overlay:textures/only.png");
    public static void main(String[] args) throws Exception {
        Layer base=new Layer("base",Map.of(SHARED,"base",BASE,"base-only"));
        Layer overlay=new Layer("overlay",Map.of(SHARED,"overlay",OVERLAY,"overlay-only"));
        PackResources pack=LayeredPackResources.open(Stream.of(base,overlay));
        check(read(pack.getResource(PackType.CLIENT_RESOURCES,SHARED)).equals("overlay"),"last active overlay wins exact resource lookup");
        check(read(pack.getResource(PackType.CLIENT_RESOURCES,BASE)).equals("base-only"),"base-only resources survive overlays");
        check(read(pack.getRootResource("pack.png")).equals("overlay"),"root resources use overlay precedence");
        check(pack.<String>getMetadataSection(null).equals("overlay"),"metadata uses overlay precedence");
        check(pack.getNamespaces(PackType.CLIENT_RESOURCES).equals(Set.of("minecraft","base","overlay")),"namespace union includes base and overlays");
        Map<Identifier,String> found=new HashMap<>();
        for(String ns:pack.getNamespaces(PackType.CLIENT_RESOURCES))pack.listResources(PackType.CLIENT_RESOURCES,ns,"textures",(id,resource)->{try{check(found.put(id,read(resource))==null,"resource enumeration is deduplicated");}catch(IOException e){throw new UncheckedIOException(e);}});
        check(found.equals(Map.of(SHARED,"overlay",BASE,"base-only",OVERLAY,"overlay-only")),"enumeration and exact lookup agree");
        pack.close();pack.close();check(base.closes==1&&overlay.closes==1,"close is idempotent and closes all layers");
        base=new Layer("base",Map.of());overlay=new Layer("overlay",Map.of());overlay.closeFailure=new IllegalStateException("overlay close");
        pack=new LayeredPackResources(List.of(base,overlay));
        try{pack.close();throw new AssertionError("close exception lost");}catch(IllegalStateException expected){check(base.closes==1&&overlay.closes==1,"one failing close cannot leak other layers");}
        Layer opened=new Layer("opened",Map.of());boolean[] streamClosed={false};
        Stream<PackResources> failing=Stream.concat(Stream.of(opened),Stream.<PackResources>generate(()->{throw new IllegalStateException("opening overlay");}).limit(1)).onClose(()->streamClosed[0]=true);
        try{LayeredPackResources.open(failing);throw new AssertionError("open failure lost");}catch(IllegalStateException expected){check(expected.getMessage().equals("opening overlay"),"partial-open failure is retained");}
        check(opened.closes==1&&streamClosed[0],"partial-open failure closes opened resources and stream");
        try{LayeredPackResources.open(Stream.empty());throw new AssertionError("empty pack accepted");}catch(IllegalArgumentException expected){check(true,"empty stream fails explicitly");}
        System.out.println("LayeredPackResourcesChecks: "+checks+" checks passed");
    }
    private static String read(IoSupplier<InputStream> supplier)throws IOException{try(var input=supplier.get()){return new String(input.readAllBytes(),StandardCharsets.UTF_8);}}
    private static IoSupplier<InputStream> bytes(String value){return ()->new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));}
    private static final class Layer implements PackResources {
        final String name;final Map<Identifier,String> values;int closes;RuntimeException closeFailure;
        Layer(String name,Map<Identifier,String> values){this.name=name;this.values=values;}
        public IoSupplier<InputStream> getRootResource(String...path){return bytes(name);}
        public IoSupplier<InputStream> getResource(PackType type,Identifier id){return values.containsKey(id)?bytes(values.get(id)):null;}
        public void listResources(PackType type,String namespace,String prefix,ResourceOutput output){values.forEach((id,value)->{if(id.getNamespace().equals(namespace)&&id.getPath().startsWith(prefix))output.accept(id,bytes(value));});}
        public Set<String> getNamespaces(PackType type){Set<String> namespaces=new HashSet<>();values.keySet().forEach(id->namespaces.add(id.getNamespace()));return namespaces;}
        @SuppressWarnings("unchecked")public <T>T getMetadataSection(MetadataSectionType<T> type){return (T)name;}
        public PackLocationInfo location(){return null;}
        public void close(){closes++;if(closeFailure!=null)throw closeFailure;}
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
}
