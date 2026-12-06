package com.upc.computer.training.cache;
import java.util.function.LongSupplier;
/** Preview scope permits reference caching; a nested write always disables it. */
public final class ReferenceReadContext {
    private static final ThreadLocal<State> CURRENT=new ThreadLocal<>();
    private static final class State {boolean preview;Long generation;State(boolean preview){this.preview=preview;}}
    public static Scope open(boolean preview){State previous=CURRENT.get();CURRENT.set(new State(preview));return new Scope(previous);}
    public static boolean preview(){return CURRENT.get()!=null&&CURRENT.get().preview;}
    public static long generation(LongSupplier source){State state=CURRENT.get();if(state==null)return source.getAsLong();if(state.generation==null)state.generation=source.getAsLong();return state.generation;}
    public static final class Scope implements AutoCloseable {private final State previous;private Scope(State previous){this.previous=previous;}public void close(){if(previous==null)CURRENT.remove();else CURRENT.set(previous);}}
}
