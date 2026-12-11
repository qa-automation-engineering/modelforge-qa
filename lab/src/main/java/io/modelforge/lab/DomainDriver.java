package io.modelforge.lab;

import java.util.Map;

/** Explicit owned-lab macro interface; not a general transport or deterministic scheduler. */
interface DomainDriver extends AutoCloseable {
    record Snapshot(Object raw,Map<String,Object> state,boolean settled,Object metadata){}
    Object command(String operation,Map<String,Object> parameters)throws Exception;
    Snapshot snapshot()throws Exception;
    Object provenance();
    void close();
}
