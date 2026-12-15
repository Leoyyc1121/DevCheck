package edu.devcheck.desktop;

import edu.devcheck.local.*;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.util.*;
import static edu.devcheck.desktop.Workbench.*;

/** Checkboxes carry the exact Surefire key. Raw XML keys are an optional fallback. */
final class MethodPicker extends VBox {
    private final FlowPane options=new FlowPane(12,6);
    private final Map<String,CheckBox> choices=new LinkedHashMap<>();
    private final ListView<String> library=new ListView<>();
    private final TextField filter=input("testFilter","搜索已有测试类或方法");
    private final Button browse;
    private final Label hint=label("","sub");
    private List<String> available=List.of();
    private long generation;

    MethodPicker() {
        super(7);
        options.setId("methodChecks");
        library.setId("testLibrary");
        library.setPrefHeight(128);
        library.setPlaceholder(label("没有匹配的本地测试","sub"));
        library.setCellFactory(l->new ListCell<>(){
            private CheckBox mirror,source;
            @Override protected void updateItem(String s,boolean empty) {
                if(mirror!=null)mirror.selectedProperty().unbindBidirectional(source.selectedProperty());
                mirror=null;source=null;
                super.updateItem(s,empty);
                if(empty || s==null) { setGraphic(null); return; }
                mirror=toggle(s);
                source=choice(s);
                mirror.selectedProperty().bindBidirectional(source.selectedProperty());
                setGraphic(mirror);
            }
        });
        browse=button("browseTests","＋ 选择已有测试",false,this::toggleLibrary);
        for(var n:List.<Control>of(filter,library)){
            n.managedProperty().bind(n.visibleProperty());n.setVisible(false);
        }
        filter.textProperty().addListener((o,a,b)->search());
        getChildren().addAll(options,row(browse,hint),filter,library);
    }

    private void toggleLibrary(){
            boolean show=!library.isVisible();
            library.setVisible(show);filter.setVisible(show);
            browse.setText(show?"收起测试列表":"＋ 选择已有测试");
            if(show) filter.requestFocus();
    }

    private static CheckBox toggle(String key) {
        int split=key.indexOf('#');
        String title=split<=0?key:key.substring(key.lastIndexOf('.',split)+1,split)+"  ·  "+key.substring(split+1);
        CheckBox b=new CheckBox(title);
        b.setMnemonicParsing(false);
        b.setUserData(key);
        b.setMaxWidth(555);
        b.setTooltip(new Tooltip(key));
        return b;
    }

    private CheckBox choice(String key) {
        return choices.computeIfAbsent(key,k->{
            CheckBox b=toggle(k);
            b.selectedProperty().addListener((o,old,chosen)->{
                if(chosen && !options.getChildren().contains(b)) options.getChildren().add(b);
            });
            return b;
        });
    }

    private void search() {
        String query=filter.getText().strip().toLowerCase(Locale.ROOT);
        library.getItems().setAll(available.stream().filter(k->k.toLowerCase(Locale.ROOT).contains(query)).toList());
    }

    void reset() {
        generation++;
        available=List.of();
        filter.clear(); search(); options.getChildren().clear(); choices.clear();hint.setText("");
        if(library.isVisible())toggleLibrary();
    }

    void select(List<String> mapped, String draftCode) {
        List<String> suggested=draftCode==null?List.of():TestCatalog.methods(draftCode);
        options.getChildren().clear();choices.clear();
        for (String k:suggested) choice(k).setSelected(true);
        for (String k:mapped) choice(k).setSelected(true);
        if(draftCode!=null && suggested.isEmpty())hint.setText("未识别到普通 @Test，可从运行结果中选择。");
        else hint.setText("勾选需要通过的测试。");
        library.refresh();
    }

    List<String> keys() {
        return choices.entrySet().stream().filter(e->e.getValue().isSelected()).map(Map.Entry::getKey).toList();
    }

    void load(Workspace workspace,MavenRunner.Result last) {
        long request=++generation;
        Thread.startVirtualThread(()->{
            try {
                var catalog=TestCatalog.scan(workspace);
                Set<String> keys=new TreeSet<>(catalog.keys());
                if(last!=null && workspace.snapshot(Workspace.Scope.TEST).hash().equals(last.run().testSuiteHash())) {
                    for(var report:last.run().reports()) keys.addAll(MavenRunner.testKeys(report.xml()));
                }
                Platform.runLater(()->{
                    if(request!=generation)return;
                    available=List.copyOf(keys);search();
                    if(catalog.unavailable()>0)hint.setText("部分文件无法解析，可在本地运行后选择实际用例。");
                });
            } catch(Exception ignored) {
                Platform.runLater(()->{ if(request==generation)hint.setText("本地测试读取失败，请刷新项目。"); });
            }
        });
    }
}
