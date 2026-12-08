using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace WorksheetDesktop
{
    static class Program
    {
        [DllImport("user32.dll")]
        static extern bool SetProcessDPIAware();

        [STAThread]
        static void Main(string[] args)
        {
            try { SetProcessDPIAware(); } catch (Exception) { }
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm(args));
        }
    }

    class MainForm : Form
    {
        const string Host = "worksheet.app";
        string lang;
        readonly WebView2 web = new WebView2();
        string smokeOut;
        string openPath;
        bool started;
        static readonly string Dir = AppDomain.CurrentDomain.BaseDirectory;
        static readonly bool Portable = File.Exists(Path.Combine(Dir, "portable"));

        public MainForm(string[] args)
        {
            for (int i = 0; i < args.Length; i++)
            {
                if (args[i] == "--smoke" && i + 1 < args.Length) { smokeOut = args[i + 1]; i++; }
                else if (args[i] == "--lang" && i + 1 < args.Length) { lang = args[i + 1]; i++; }
                else if (!args[i].StartsWith("--") && File.Exists(args[i])) openPath = args[i];
            }
            Text = "Worksheet";
            BackColor = Color.FromArgb(20, 16, 12);
            StartPosition = FormStartPosition.CenterScreen;
            Rectangle area = Screen.PrimaryScreen.WorkingArea;
            Size = new Size(Math.Min(1280, area.Width - 60), Math.Min(900, area.Height - 60));
            MinimumSize = new Size(420, 400);
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch (Exception) { }
            web.Dock = DockStyle.Fill;
            Controls.Add(web);
            Load += OnLoad;
        }

        async void OnLoad(object sender, EventArgs e)
        {
            try
            {
                string data = Portable ? Path.Combine(Dir, "data") : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Worksheet", smokeOut == null ? "data" : "smoke");
                CoreWebView2Environment env = await CoreWebView2Environment.CreateAsync(null, data);
                await web.EnsureCoreWebView2Async(env);
            }
            catch (Exception ex)
            {
                if (smokeOut != null) { File.WriteAllText(smokeOut, "NO WEBVIEW " + ex.Message); Close(); return; }
                if (MessageBox.Show(this, "Worksheet needs the Microsoft Edge WebView2 Runtime, which is not on this computer.\n\nOpen Microsoft's download page?", "Worksheet", MessageBoxButtons.YesNo, MessageBoxIcon.Warning) == DialogResult.Yes)
                    Outside("https://developer.microsoft.com/microsoft-edge/webview2/");
                Close();
                return;
            }
            CoreWebView2 core = web.CoreWebView2;
            core.SetVirtualHostNameToFolderMapping(Host, Path.Combine(Dir, "web"), CoreWebView2HostResourceAccessKind.Allow);
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.AreDevToolsEnabled = false;
            core.NavigationStarting += (o, n) =>
            {
                string u = n.Uri ?? "";
                if (u.StartsWith("https://" + Host + "/app/") || u.StartsWith("blob:") || u.StartsWith("about:") || u.StartsWith("data:")) return;
                n.Cancel = true;
                Outside(u);
            };
            core.NewWindowRequested += (o, n) => { n.Handled = true; Outside(n.Uri ?? ""); };
            core.DownloadStarting += OnDownload;
            core.NavigationCompleted += async (o, n) => { await Started(n.IsSuccess); };
            await core.AddScriptToExecuteOnDocumentCreatedAsync("window.WorksheetDesktop={version:" + Build.Version + ",portable:" + (Portable ? "true" : "false") + "};");
            if (lang == null) lang = System.Globalization.CultureInfo.CurrentUICulture.TwoLetterISOLanguageName;
            bool hr = lang == "hr" && File.Exists(Path.Combine(Dir, "web", "app", "hr", "index.html"));
            core.Navigate("https://" + Host + (hr ? "/app/hr/index.html" : "/app/index.html"));
        }

        void Outside(string uri)
        {
            string u = uri;
            if (u.StartsWith("https://" + Host + "/")) u = Build.Site + u.Substring(("https://" + Host).Length);
            if (!u.StartsWith("https://") && !u.StartsWith("http://")) return;
            try { Process.Start(u); } catch (Exception) { }
        }

        void OnDownload(object sender, CoreWebView2DownloadStartingEventArgs d)
        {
            CoreWebView2Deferral wait = d.GetDeferral();
            BeginInvoke(new Action(() =>
            {
                try
                {
                    using (SaveFileDialog dlg = new SaveFileDialog())
                    {
                        dlg.FileName = Path.GetFileName(d.ResultFilePath);
                        dlg.Filter = "All files (*.*)|*.*";
                        dlg.OverwritePrompt = true;
                        if (dlg.ShowDialog(this) == DialogResult.OK) { d.ResultFilePath = dlg.FileName; d.Handled = true; }
                        else d.Cancel = true;
                    }
                }
                finally { wait.Complete(); }
            }));
        }

        async Task Started(bool ok)
        {
            if (started) return;
            started = true;
            if (smokeOut != null)
            {
                string r;
                try
                {
                    await Task.Delay(2500);
                    r = ok ? await web.CoreWebView2.ExecuteScriptAsync("(function(){try{Worksheet.clear();Worksheet.add('x := 6*7');Worksheet.add('x =');return JSON.stringify({desktop:window.WorksheetDesktop,lang:document.documentElement.lang,buttons:[].slice.call(document.querySelectorAll('#sbar button')).slice(0,8).map(function(b){return b.textContent}),results:SheetPage.results.map(function(r){return r&&(r.error||r.shown)}),text:document.querySelector('#paper').innerText,play:!!document.querySelector('#playbtn'),note:document.querySelector('#webnote').textContent});}catch(e){return 'ERROR '+e.message}})()") : "NAVIGATION FAILED";
                }
                catch (Exception ex) { r = "ERROR " + ex.Message; }
                File.WriteAllText(smokeOut, r, Encoding.UTF8);
                Close();
                return;
            }
            if (openPath != null) await OpenFile(openPath);
            await CheckUpdate();
        }

        static string Js(string s)
        {
            StringBuilder b = new StringBuilder("\"");
            foreach (char c in s)
            {
                if (c == '"' || c == '\\') b.Append('\\').Append(c);
                else if (c < 0x20 || c > 0x7e) b.Append("\\u").Append(((int)c).ToString("x4"));
                else b.Append(c);
            }
            return b.Append('"').ToString();
        }

        async Task OpenFile(string path)
        {
            try
            {
                string text = File.ReadAllText(path, Encoding.UTF8);
                string name = Path.GetFileNameWithoutExtension(path);
                await web.CoreWebView2.ExecuteScriptAsync("(function(){try{var r=SheetFile.read(" + Js(text) + ");if(!r.doc.title)r.doc.title=" + Js(name) + ";SheetPage.load(r.doc);}catch(e){alert('This file could not be opened: '+e.message);}})()");
            }
            catch (Exception ex) { MessageBox.Show(this, "This file could not be opened: " + ex.Message, "Worksheet", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
        }

        async Task CheckUpdate()
        {
            try
            {
                ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
                using (HttpClient http = new HttpClient())
                {
                    http.Timeout = TimeSpan.FromMinutes(5);
                    http.DefaultRequestHeaders.UserAgent.ParseAdd("Worksheet-Windows/" + Build.Version);
                    string j = await http.GetStringAsync("https://api.github.com/repos/" + Build.Repo + "/releases/latest");
                    Match m = Regex.Match(j, "\"tag_name\"\\s*:\\s*\"v(\\d+)\"");
                    if (!m.Success) return;
                    int latest = int.Parse(m.Groups[1].Value);
                    if (latest <= Build.Version || j.IndexOf(Build.Setup, StringComparison.Ordinal) < 0) return;
                    if (MessageBox.Show(this, "Worksheet " + latest + " is available. You have version " + Build.Version + ".\n\nDo you want to update?" + (Portable ? "\n\nThe download page opens; unpack the new zip over this folder." : ""), "Worksheet", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
                    if (Portable) { Outside(Build.Site + "/#install"); return; }
                    byte[] setup = await http.GetByteArrayAsync("https://github.com/" + Build.Repo + "/releases/latest/download/" + Build.Setup);
                    string tmp = Path.Combine(Path.GetTempPath(), Build.Setup);
                    File.WriteAllBytes(tmp, setup);
                    Process.Start(tmp);
                    Close();
                }
            }
            catch (Exception) { }
        }
    }
}
