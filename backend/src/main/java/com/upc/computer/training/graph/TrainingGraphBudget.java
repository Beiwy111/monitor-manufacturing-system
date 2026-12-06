package com.upc.computer.training.graph;
import com.upc.computer.assistant.v2.tools.graphexport.GraphExport;
import com.upc.computer.common.BusinessException;
/** Same schema-v1 bounds as the existing Python business-graph maintenance validator. */
final class TrainingGraphBudget {
    static final int MAX_ITEMS=5000,PROBE_LIMIT=MAX_ITEMS+1;
    private TrainingGraphBudget() {}
    static void require(GraphExport source){if(source.nodes().size()>MAX_ITEMS||source.edges().size()>MAX_ITEMS)throw new BusinessException(413,"追溯样本超过5000个节点或关系，请缩小来源范围");}
}
