package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.util.*;
import java.util.function.Consumer;

import static edu.devcheck.desktop.Workbench.*;

/** Selection for the next batch is independent of the draft currently being reviewed. */
final class DraftBoard {
    final MenuButton choose = new MenuButton();
    final FlowPane progress = new FlowPane(7,6);
    private final Map<String,CheckBox> options = new LinkedHashMap<>();
    private final Map<String,Button> tasks = new LinkedHashMap<>();
    private final Consumer<JsonNode> open;
    private final Consumer<String> showError;

    DraftBoard(Consumer<JsonNode> open,Consumer<String> showError) {
        this.showError=showError;
        this.open=open;
        choose.setId("batchCriteria");
        choose.setMnemonicParsing(false);
        choose.getStyleClass().add("batchChoice");
        progress.setId("batchProgress");
        progress.setManaged(false);
        choose.setMaxWidth(Double.MAX_VALUE);
        choose.setMinWidth(0);
        HBox.setHgrow(choose,Priority.ALWAYS);
    }

    void reset() {
        options.clear();
        choose.getItems().clear();
        clearTasks();
        caption();
    }

    void clearTasks() {
        progress.getChildren().clear();
        progress.setManaged(false);
        tasks.clear();
    }

    void bind(Api.State state,String active) {
        reset();
        var all = new MenuItem("全选有源码的条件");
        all.setOnAction(e->options.values().forEach(c->c.setSelected(!c.isDisable())));
        var none = new MenuItem("清空选择");
        none.setOnAction(e->options.values().forEach(c->c.setSelected(false)));
        choose.getItems().addAll(all,none,new SeparatorMenuItem());
        for (var ac:state.info().path("criteria")) {
            String id=ac.path("acId").asText();
            String text=ac.path("text").asText().replaceAll("\\s+"," ");
            boolean missing=ac.has("selectedPaths") && ac.path("selectedPaths").isEmpty();
            var item=new CheckBox(id+"  ·  "+(missing?"请先关联源码   ":"")
                    +text.substring(0,Math.min(text.length(),42)));
            item.setMnemonicParsing(false);
            item.setTooltip(new Tooltip(text));
            var entry=new CustomMenuItem(item,false);
            entry.setUserData(id);
            item.setDisable(missing);
            options.put(id,item);
            choose.getItems().add(entry);
            item.selectedProperty().addListener((o,a,b)->caption());
        }
        focus(active);
    }

    void setSelection(List<String> ids) {
        options.forEach((key,item)->item.setSelected(ids.contains(key) && !item.isDisable()));
        caption();
    }

    void focus(String id) {
        options.forEach((key,item)->item.setSelected(key.equals(id) && !item.isDisable()));
        caption();
    }

    List<String> selected() {
        return options.entrySet().stream().filter(e->e.getValue().isSelected()).map(Map.Entry::getKey).toList();
    }
    private void caption() {
        var ids=selected();
        choose.setText(ids.isEmpty()?"选择生成条件（可多选）":ids.size()==1?options.get(ids.getFirst()).getText():
                "已选 "+ids.size()+" 条  ·  "+ids.getFirst()+" 等");
        choose.setTooltip(new Tooltip(String.join("\n",ids.stream().map(id->options.get(id).getText()).toList())));
    }

    void update(String id,String status,JsonNode result) {
        Button action=tasks.computeIfAbsent(id,key->{
            var b=new Button();
            b.setMnemonicParsing(false);
            b.setId("job-"+key);
            b.getStyleClass().add("batchTask");
            progress.getChildren().add(b);
            progress.setManaged(true);
            return b;
        });
        boolean failed=result==null && !Set.of("排队中","生成中","已取消","已停止等待，可刷新历史").contains(status);
        action.setDisable(result==null && !failed);
        action.setOnAction(e->{
            if(failed)showError.accept(id+" · "+status);
            else open.accept(result);
        });
        action.setStyle(failed?"-fx-opacity: 1; -fx-text-fill: #8c361e; -fx-background-color: #ffede8;":"");
        action.setText(id+"  ·  "+(failed?"生成失败 · 查看原因":status));
        action.setTooltip(new Tooltip(status));
    }
}
