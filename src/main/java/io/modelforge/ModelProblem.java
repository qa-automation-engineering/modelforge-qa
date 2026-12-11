package io.modelforge;

/** Structured diagnostics retain machine codes and source pointers without executable input. */
public final class ModelProblem extends IllegalArgumentException {
    private static final long serialVersionUID=1L;
    private final String code,pointer;
    private final transient Object diagnostics;
    public ModelProblem(String code,String detail,String pointer,Object diagnostics){super(code+": "+detail);this.code=code;this.pointer=pointer;this.diagnostics=diagnostics;}
    public Object json(){return Json.obj("status","INVALID_INPUT","code",code,"severity","ERROR","pointer",pointer,"detail",getMessage(),"diagnostics",diagnostics);}
}
