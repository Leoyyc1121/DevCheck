package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.local.DiffFacts;
import javafx.collections.FXCollections;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.List;
import static edu.devcheck.desktop.Workbench.*;
import static edu.devcheck.desktop.Api.items;

/** Separate facts, bounded inference and non-executable advice. Virtualize large diffs. */
final class ChangeColumns extends VBox {
    ChangeColumns(JsonNode report, String caption, String status) {
        super(9);
        setId("changeResult");
        var facts=items(report.path("changes"));
        var impacts=items(report.path("impacts"));
        boolean local=!report.has("reportId");
        boolean valid=!local && ChangeReport.validSuggestions(report);
        var advice=valid ? items(report.path("suggestedChecks")) : List.<JsonNode>of();
        long count=facts.stream().filter(ChangeReport::active).count();
        long skipped=facts.stream().filter(f->"SKIPPED".equals(f.path("type").asText())).count();
        String summary=count==0?"无净变化":"净变化 "+count;
        String context=String.join("   ",items(report.path("criteria")).stream()
                .map(c->c.path("acId").asText()+" · r"+c.path("revision").asInt()).toList());
        var heading=label(caption+"   /   "+status,"heading");
        heading.setId("changeVersion");
        var version=label("基准  "+report.path("baselineCommitSha").asText()+"\n快照  "
                +report.path("workingTreeSnapshotId").asText()
                +(context.isBlank()?"":"\n历史关联  "+context),"version");
        version.setId("changeHashes");
        var meta=new VBox(5,heading,collapsed("版本与范围",version));
        meta.getStyleClass().add("changeMeta");
        String reason=report.path("suggestionReason").asText("");
        String disposition=report.path("suggestionStatus").asText();
        boolean rejected=!local && ChangeReport.directionRejected(report);
        String empty=rejected?"建议未通过边界方向核对，已隐藏。请查看「全部改动」中的基准和工作区条件，复测两侧相等时的结果。"
                :local?(count>0?"点击上方「AI 变更分析」，查看功能、架构、潜在影响及复测建议。":"无可分析净变化，无需模型"):
                !valid?"旧版或缺少可核对的建议依据，不展示建议":
                "UNAVAILABLE".equals(disposition)?"未获得可核对的完整分析，仍可查看改动事实\n"+reason:ChangeReport.notRequestedSummary(report);
        GridPane grid=new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        for (int i=0;i<2;i++) {
            var widths=new ColumnConstraints();
            widths.setPercentWidth(50);
            grid.getColumnConstraints().add(widths);
        }
        grid.add(column(report,"facts","全部改动",summary+" · 抵消 "+(facts.size()-count-skipped)+" · 跳过 "+skipped,
                facts,"无差异，当前范围内没有变更"),0,0);
        grid.add(column(report,"impacts","可能影响","一跳静态依赖 · "+impacts.size(),
                impacts,"缺少可追溯的静态影响证据"),0,1);
        String note=local ? "比较结果已就绪" : rejected?"方向未核实":!advice.isEmpty()
                ? (advice.getFirst().hasNonNull("overview")?"根据本次差异生成 · 请核对实际行为":"历史验证建议")
                : "本次没有可用的分析";
        grid.add(column(report,"checks","AI 变更分析与验证建议",note,advice,empty),1,0,1,2);
        getChildren().addAll(meta,grid);
    }

    private VBox column(JsonNode report,String id,String title,String detail,List<JsonNode> entries,String empty) {
        var view=new ListView<>(FXCollections.observableArrayList(entries));
        view.setId(id);
        view.setMinWidth(0);
        view.setPrefHeight(id.equals("checks")?510:220);
        VBox.setVgrow(view,Priority.ALWAYS);
        view.setPlaceholder(label(empty,"sub"));
        view.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(JsonNode item,boolean blank) {
                super.updateItem(item,blank);
                if (blank || item==null) { setGraphic(null); return; }
                VBox lines=entry(report,item);
                lines.prefWidthProperty().bind(list.widthProperty().subtract(38));
                setGraphic(lines);
            }
        });
        var column=new VBox(6,label(title,"heading"),label(detail,"sub"),view);
        column.setMinWidth(0);
        column.getStyleClass().add("changeColumn");
        return column;
    }

    private static VBox entry(JsonNode report,JsonNode item) {
        var lines=new VBox(5);
        boolean full=item.hasNonNull("overview");
        if (full) {
            var overview=item.path("overview");
            lines.setSpacing(9);
            lines.getChildren().add(label("功能变化","heading"));
            for (var value:overview.path("functionality"))
                lines.getChildren().add(label("•  "+value.asText(),"detail"));
            lines.getChildren().addAll(label("架构变化","heading"),label(overview.path("architecture").asText(),"detail"),
                    label("潜在影响","heading"),label(item.path("reason").asText(),"detail"),
                    label("验证建议","heading"),label(item.path("text").asText(),"detail"));
        } else if (item.has("type")) {
            lines.getChildren().add(label(ChangeNarrative.describe(report,item),"detail"));
        } else {
            lines.getChildren().add(label(item.path("path").asText(item.path("text").asText()),"detail"));
        }
        if (!full && item.has("reason")) lines.getChildren().add(label(item.path("reason").asText(),"sub"));
        for (String name:List.of("changeId","impactId","changeIds","possibleImpactIds")) {
            var node=item.path(name);
            String ids=node.isTextual()?node.asText():join(node);
            if (!ids.isBlank()) Tooltip.install(lines,new Tooltip(ids));
        }
        if (item.path("sourceRefs").isEmpty() && !"SKIPPED".equals(item.path("type").asText()))
            lines.getChildren().add(label("无片段证据","sub"));
        VBox citations=full?new VBox(3):lines;
        for (var ref:item.path("sourceRefs")) {
            var source=DiffFacts.resolveSourceLocation(report,ref.asText());
            if (!source.isLocated()) {
                citations.getChildren().add(label("无法定位 · "+source.reason(),"missingSource"));
                continue;
            }
            String side=source.side()==null?"旧版 · 侧别未知":source.side()==DiffFacts.SourceSide.BASELINE?"基准":"工作区";
            String path=source.path();
            var link=new Hyperlink(side+" · "+path.substring(path.lastIndexOf('/')+1)+"  L"+source.startLine());
            link.setWrapText(true);
            link.getStyleClass().add("citation");
            link.setTooltip(new Tooltip(path+" · "+ref.asText()));
            link.setOnAction(e->{
                var dialog=new Alert(Alert.AlertType.INFORMATION,"",ButtonType.CLOSE);
                dialog.initOwner(link.getScene().getWindow());
                dialog.setTitle("DevCheck · 来源证据");
                dialog.setHeaderText(side+" · "+path+"  L"+source.startLine()+"\n"+source.sourceId());
                dialog.setResizable(true);
                var text=area("sourceSnippet",15,false);
                text.setPrefWidth(640);
                StringBuilder body=new StringBuilder();
                int line=source.startLine();
                for (var s:source.text().lines().toList()) body.append(line++).append("   ").append(s).append('\n');
                text.setText(body.toString());
                dialog.getDialogPane().setContent(new VBox(8,label("仅显示当时记录的原始片段","sub"),text));
                dialog.showAndWait();
            });
            citations.getChildren().add(link);
        }
        if (full) lines.getChildren().add(collapsed("查看依据 · "+item.path("sourceRefs").size()+" 处",citations));
        return lines;
    }

    private static String join(JsonNode array) {
        return String.join(" · ",items(array).stream().map(JsonNode::asText).toList());
    }
}
