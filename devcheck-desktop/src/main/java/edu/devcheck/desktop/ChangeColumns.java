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
    private final Api.State state;
    ChangeColumns(JsonNode report, String caption, String status, Api.State state) {
        super(9);
        this.state=state;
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
                +report.path("workingTreeSnapshotId").asText()+"\n条件  "
                +(context.isBlank()?(report.has("criteria")?"未选择":"旧版未记录"):context),"version");
        version.setId("changeHashes");
        var meta=new VBox(5,heading,collapsed("版本与范围",version));
        meta.getStyleClass().add("changeMeta");
        String reason=report.path("suggestionReason").asText("");
        String disposition=report.path("suggestionStatus").asText();
        boolean rejected=!local && ChangeReport.directionRejected(report);
        String empty=rejected?"建议未通过边界方向核对，已隐藏。请查看「全部改动」中的基准和工作区条件，复测两侧相等时的结果。"
                :local?(count>0?"仅本地比较，尚未请求建议":"无可分析净变化，无需模型"):
                !valid?"旧版或缺少可核对的建议依据，不展示建议":
                "UNAVAILABLE".equals(disposition)?"模型不可用 · 已降级，事实仍可查看\n"+reason:ChangeReport.notRequestedSummary(report);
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
        var refs=items(report.path("criteria"));
        grid.add(column(report,"criterionReviews","按需求审查","已选 "+refs.size()+" 项 · 仅判断关联，不代替测试",
                refs,"可选择需求查看相关改动，不影响左侧全部差异"),1,0);
        grid.add(column(report,"impacts","可能影响","一跳静态依赖 · "+impacts.size(),
                impacts,"缺少可追溯的静态影响证据"),0,1);
        grid.add(column(report,"checks","验证建议",rejected?"方向未核实":local?"尚未提交":disposition.isBlank()?"旧版":disposition,
                advice,empty),1,1);
        getChildren().addAll(meta,grid);
    }

    private VBox column(JsonNode report,String id,String title,String detail,List<JsonNode> entries,String empty) {
        var view=new ListView<>(FXCollections.observableArrayList(entries));
        view.setId(id);
        view.setMinWidth(0);
        view.setPrefHeight(224);
        view.setPlaceholder(label(empty,"sub"));
        view.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(JsonNode item,boolean blank) {
                super.updateItem(item,blank);
                if (blank || item==null) { setGraphic(null); return; }
                VBox lines=id.equals("criterionReviews")
                        ? new VBox(label(ChangeNarrative.review(report,item,state),"detail")) : entry(report,item);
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
        if (item.has("type")) {
            lines.getChildren().add(label(ChangeNarrative.describe(report,item),"detail"));
        } else {
            lines.getChildren().add(label(item.path("path").asText(item.path("text").asText()),"detail"));
        }
        if (item.has("reason")) lines.getChildren().add(label(item.path("reason").asText(),"sub"));
        for (String name:List.of("changeId","impactId","changeIds","possibleImpactIds")) {
            var node=item.path(name);
            String ids=node.isTextual()?node.asText():join(node);
            if (!ids.isBlank()) Tooltip.install(lines,new Tooltip(ids));
        }
        if (item.path("sourceRefs").isEmpty() && !"SKIPPED".equals(item.path("type").asText()))
            lines.getChildren().add(label("无片段证据","sub"));
        for (var ref:item.path("sourceRefs")) {
            var source=DiffFacts.resolveSourceLocation(report,ref.asText());
            if (!source.isLocated()) {
                lines.getChildren().add(label("无法定位 · "+source.reason(),"missingSource"));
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
            lines.getChildren().add(link);
        }
        return lines;
    }

    private static String join(JsonNode array) {
        return String.join(" · ",items(array).stream().map(JsonNode::asText).toList());
    }
}
