using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Windows.Forms;

// Thin Windows entry point. All database and server lifecycle decisions stay in the Java launcher.
internal static class DevCheck {
    [STAThread]
    static int Main() {
        Application.EnableVisualStyles();
        string root = AppDomain.CurrentDomain.BaseDirectory;
        if (!File.Exists(Path.Combine(root,"Start-DevCheck.cmd")) || !File.Exists(Path.Combine(root,"mvnw.cmd"))) {
            MessageBox.Show("请将 DevCheck.exe 放在含 Start-DevCheck.cmd 的项目根目录，或使用快捷方式。","DevCheck");
            return 2;
        }
        using (var splash = new Form { Text="DevCheck", StartPosition=FormStartPosition.CenterScreen,
                FormBorderStyle=FormBorderStyle.FixedDialog, ControlBox=false, ClientSize=new Size(420,105),
                BackColor=Color.White, AutoScaleMode=AutoScaleMode.Dpi }) {
            var label = new Label { Text="正在启动 DevCheck，首次准备依赖可能需要几分钟…",
                    Dock=DockStyle.Fill, TextAlign=ContentAlignment.MiddleCenter,
                    Font=new Font("Microsoft YaHei UI",10), ForeColor=Color.FromArgb(18,65,72) };
            splash.Controls.Add(label);
            splash.Controls.Add(new ProgressBar { Dock=DockStyle.Bottom, Height=5, Style=ProgressBarStyle.Marquee });
            splash.Show();
            Application.DoEvents();
            var info = new ProcessStartInfo(Path.Combine(Environment.SystemDirectory,"cmd.exe"),
                    "/D /C Start-DevCheck.cmd") {
                WorkingDirectory=root, UseShellExecute=false, CreateNoWindow=true,
                RedirectStandardOutput=true, RedirectStandardError=true
            };
            info.EnvironmentVariables["DEV_CHECK_NONINTERACTIVE"]="1";
            using (var process = new Process { StartInfo=info }) {
                process.OutputDataReceived += delegate(object sender, DataReceivedEventArgs data) {
                    string s = data.Data ?? "";
                    if (s.StartsWith("DevCheck model check: Tongji HTTP 200, chat response received"))
                        Console.WriteLine("DevCheck model check: Tongji HTTP 200, chat response received");
                    if (s.StartsWith("DevCheck desktop connected: REAL"))
                        Console.WriteLine("DevCheck desktop connected: REAL");
                    if (s.StartsWith("DevCheck desktop ready") || s.StartsWith("DevCheck desktop connected:"))
                        splash.BeginInvoke(new Action(splash.Hide));
                    else if (s.StartsWith("[DevCheck 3/3]"))
                        splash.BeginInvoke(new Action(delegate { label.Text="正在打开 JavaFX 工作台…"; }));
                    else if (s.StartsWith("[DevCheck 1/3]") || s.StartsWith("[DevCheck 2/3]"))
                        splash.BeginInvoke(new Action(delegate { label.Text=s.Contains("1/3")
                            ? "正在检查本机服务和 PostgreSQL…" : "正在连接开发服务…"; }));
                };
                process.ErrorDataReceived += delegate { };
                try {
                    process.Start();
                    process.BeginOutputReadLine();
                    process.BeginErrorReadLine();
                    while (!process.WaitForExit(100)) Application.DoEvents();
                    process.WaitForExit();
                    if (process.ExitCode==0) return 0;
                } catch (System.ComponentModel.Win32Exception) { }
                splash.Hide();
                MessageBox.Show("启动失败。请检查 JDK 21、Docker 或已有后端，双击 Start-DevCheck.cmd 查看详细错误。","DevCheck");
                return 1;
            }
        }
    }
}
