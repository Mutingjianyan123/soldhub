using System.Text.RegularExpressions;
using System.Windows.Automation;
using System.Windows;
using Element=System.Windows.Automation.AutomationElement;
using Kind=System.Windows.Automation.ControlType;
using Box=System.Windows.Rect;

namespace Jianlian;

internal record Line(string Role,string Text);
internal record Item(string Id,string Label,string Kind);
internal record Snapshot(string Title,string Context,List<Line> Messages,List<Item> Side,List<Item> Actions,
                         bool CanType,bool Busy,bool Draft,bool Earlier);
internal sealed class Node
{
    internal readonly Element Element;
    internal readonly ControlType Type;
    internal readonly string Name;
    internal readonly string Class;
    internal readonly Box Box;
    internal readonly bool Password, Enabled;
    internal readonly Node? Parent;
    internal Node(Element el, Node? parent)
    {
        Element=el; Parent=parent;
        var p=el.Cached;
        Password=p.IsPassword; Enabled=p.IsEnabled; Type=p.ControlType; Box=p.BoundingRectangle;
        Class=p.ClassName??"";
        Name=Password || Type==Kind.Edit ? "" : (p.Name??"").Trim();
    }
    internal bool Has(string token) => Class.Contains(token,StringComparison.OrdinalIgnoreCase);
    internal bool Below(Node? ancestor)
    {
        if (ancestor==null) return false;
        for (var p=Parent;p!=null;p=p.Parent) if(p==ancestor)return true;
        return false;
    }
    internal bool Under(ControlType type)
    {
        for (var p=Parent;p!=null;p=p.Parent) if(p.Type==type)return true;
        return false;
    }
    internal string Runtime => string.Join(".",Element.GetRuntimeId());
}
internal sealed class WindowLink(Target target): IWindowLink
{
    private sealed record Model(Snapshot State,Dictionary<string,Node> Buttons,Node? Composer,Node? Area,List<Node> Nodes);
    private static readonly Regex SendLabel = new(@"^(send( message| prompt)?|发送(消息|提示|请求|聊天内容)?|提交(消息|提示)?)(\s*[\(（].*)?$",RegexOptions.IgnoreCase);
    private static readonly Regex StopLabel = new(@"^(stop( generating| response| streaming| task)?|停止(生成|回复|响应|任务|输出|回答)?)$",RegexOptions.IgnoreCase);
    private static readonly Regex NewLabel = new(@"^(新(建|的|开)?(聊天|对话|会话|线程|任务)|New (chat|thread|conversation|task)|Start a new chat)$",RegexOptions.IgnoreCase);
    private static readonly Regex SideLabel = new(@"^(切换|打开|显示|展开|收起|关闭)(边栏|侧栏|侧边栏)|^(toggle|open|close|show) sidebar",RegexOptions.IgnoreCase);
    private static readonly Regex RoleUser = new(@"^(你|您|用户|我)(说|的消息|发送)?[：:]?$|^you( said)?[：:]?$",RegexOptions.IgnoreCase);
    private static readonly Regex RoleBot = new(@"^(ChatGPT|助手|助理|Assistant|Codex|GPT)( 说|说| said|的消息)?[：:]?$",RegexOptions.IgnoreCase);
    private static readonly Regex TimeLabel = new(@"^([01]?\d|2[0-3])[：:][0-5]\d(\s?(AM|PM))?$",RegexOptions.IgnoreCase);
    private string? lastFrame;
    private int fw,fh;
    private string? lastFrameContext;
    private DateTime frameAt;
    private readonly Target selected=target;

    internal string Diagnostics()
    {
        selected.Check();
        var t=Stopwatch.StartNew();
        var model=Read();
        var ms=t.ElapsedMilliseconds;
        string capture;
        try
        {
            using var img=Win.Capture(selected);
            var jpeg=Win.Jpeg(img);
            capture=$"{img.Width}x{img.Height} ({jpeg.Length} bytes)";
        }
        catch(Exception e){capture=e.GetType().Name+" "+(e as LinkError)?.Key;}
        var s=model.State;
        return $"nodes={model.Nodes.Count}, self={s.Messages.Count(l=>l.Role=="me")}, assistant={s.Messages.Count(l=>l.Role=="assistant")}, side={s.Side.Count}, actions={string.Join(",",s.Actions.Select(a=>a.Kind))}, compose={s.CanType}, draft={s.Draft}, busy={s.Busy}, elapsed={ms} ms, capture={capture}";
    }
    private List<Node> Load()
    {
        selected.Check();
        var root=Element.FromHandle(selected.Handle);
        var request=new CacheRequest{ TreeScope=TreeScope.Subtree,TreeFilter=Automation.ControlViewCondition,AutomationElementMode=AutomationElementMode.Full };
        foreach (var property in new[]{Element.NameProperty,Element.ClassNameProperty,Element.BoundingRectangleProperty,Element.IsPasswordProperty,Element.IsEnabledProperty,Element.ControlTypeProperty,Element.RuntimeIdProperty})
            request.Add(property);
        var view=root.GetUpdatedCache(request);
        var all=new List<Node>();
        void Walk(Element el, Node? parent, int depth)
        {
            if (depth>65 || all.Count>13000) return;
            var n=new Node(el,parent);
            all.Add(n);
            if(n.Password || n.Type==Kind.Edit) return;
            var children=el.CachedChildren;
            if(children!=null) foreach (Element c in children) Walk(c,n,depth+1);
        }
        Walk(view,null,0);
        selected.Check();
        return all;
    }
    private static string Clip(string text,int max) => text.Length>max? text[..max]+"…" : text;
    private static string Content(Node node)
    {
        if(node.Password) throw new LinkError("no_editor");
        if(node.Element.TryGetCurrentPattern(ValuePattern.Pattern,out var pattern)) return ((ValuePattern)pattern).Current.Value;
        if(node.Element.TryGetCurrentPattern(TextPattern.Pattern,out pattern)) return ((TextPattern)pattern).DocumentRange.GetText(16000);
        throw new LinkError("no_editor");
    }
    private static string Clean(string s) => s.Replace("\r","").Replace("\u200b","").Replace("\uFFFC","").Trim();
    private Model Read()
    {
        var list=Load();
        var doc=list.FirstOrDefault(n=>n.Type==Kind.Document);
        if(doc==null) throw new LinkError("layout");
        var nodes=list.Where(n=>n.Below(doc)).ToList();
        var nav=nodes.FirstOrDefault(n=>n.Has("app-shell-left-panel")) ??
                nodes.FirstOrDefault(n=>n.Has("Navigation-")||n.Has("sidebar") && n.Box.Width>140 && n.Box.Height>300);
        var area=nodes.FirstOrDefault(n=>n.Type==Kind.Group && (n.Name is "对话" or "聊天记录" or "Conversation" or "Thread") && n.Box.Width>250)
                 ?? nodes.FirstOrDefault(n=>n.Has("scrollContainer")&&!n.Below(nav) && n.Box.Width>250);
        var compose=nodes.Where(n=>n.Type==Kind.Edit && !n.Password && n.Enabled && !n.Below(nav) && !n.Box.IsEmpty && n.Box.Width>100 &&
                         (n.Has("ProseMirror") || n.Has("prompt-textarea") || n.Has("composer") || n.Has("promptTextArea")))
                         .OrderByDescending(n=>n.Box.Bottom).FirstOrDefault();
        var header=nodes.FirstOrDefault(n=>n.Has("shell-header-controls"));
        var title=nodes.FirstOrDefault(n=>n.Below(header) && n.Type==Kind.Button && n.Box.Width>140 && n.Name.Length>0)?.Name;
        if(string.IsNullOrWhiteSpace(title)) title=doc.Name.Length>0?doc.Name:Win.Title(selected.Handle);
        if (string.IsNullOrWhiteSpace(title)) title="ChatGPT";
        var key=Wire.Hash(selected.Handle+"|"+doc.Runtime+"|"+title+"|"+compose?.Runtime)[..24];
        var side=new List<Item>(); var actions=new List<Item>();
        var map=new Dictionary<string,Node>();
        void Add(Node n,string kind,List<Item> items)
        {
            if (n.Name.Length==0 || !n.Enabled || items.Count>=90) return;
            string id=Wire.Hash(key+"|"+kind+"|"+n.Name+"|"+n.Runtime)[..24];
            if (!map.TryAdd(id,n)) return;
            items.Add(new Item(id,Clip(n.Name,120),kind));
        }
        bool busy=false;
        foreach(var n in nodes)
        {
            if (n.Type!=Kind.Button && n.Type!=Kind.Hyperlink) continue;
            if (n.Name.Length==0 || n.Password || n.Under(Kind.Button) || n.Box.IsEmpty) continue;
            if (n.Below(nav) || (nav==null && n.Box.X<doc.Box.Left+doc.Box.Width*0.26 && n.Box.Width>90 && !n.Below(area)))
            {
                if (NewLabel.IsMatch(n.Name)) {Add(n,"new",actions); continue;}
                if (n.Box.Width<85 || n.Name.Length>350 || n.Has("section-toggle")) continue;
                if (n.Under(Kind.ListItem) || n.Type==Kind.Hyperlink || n.Name is "Codex" or "ChatGPT" or "聊天" or "对话" or "项目" or "任务" or "工作")
                    Add(n,n.Name is "Codex" or "ChatGPT" or "聊天" or "对话" or "项目" or "任务" or "工作"?"mode":"thread",side);
                continue;
            }
            if (NewLabel.IsMatch(n.Name) && !n.Below(area)) Add(n,"new",actions);
            else if (SideLabel.IsMatch(n.Name) && !n.Below(area)) Add(n,"sidebar",actions);
            else if (n.Name is "返回" or "Back" && n.Box.Top < doc.Box.Top+90) Add(n,"back",actions);
            else if (StopLabel.IsMatch(n.Name) && NearComposer(n,compose)) { Add(n,"stop",actions);busy=true; }
        }
        bool draft=false;
        if(compose!=null) try { draft=Clean(Content(compose)).Length>0; } catch { compose=null; }
        var lines=Extract(nodes,area,nav,compose,header,doc,out bool earlier);
        var s=new Snapshot(Clip(title,120),key,lines,side,actions,compose!=null,busy,draft,earlier);
        return new Model(s,map,compose,area,nodes);
    }
    private static bool NearComposer(Node button,Node? edit)
    {
        if(edit==null||button.Box.IsEmpty||button.Type!=Kind.Button) return false;
        return button.Box.Left>=edit.Box.Left-40 && button.Box.Right<edit.Box.Right+160 &&
               button.Box.Bottom>=edit.Box.Top-10 && button.Box.Top<=edit.Box.Bottom+88;
    }
    private static List<Line> Extract(List<Node> nodes, Node? area,Node? nav,Node? compose,Node? header,Node doc,out bool earlier)
    {
        var lines=new List<Line>();
        string role="assistant";
        bool boundary=true,roleKnown=false;
        var bounds=area?.Box ?? doc.Box;
        double previousTop=double.MinValue;
        var composeRoot=compose?.Parent;
        if(composeRoot==area||composeRoot==doc||composeRoot?.Box.Height>bounds.Height*.75) composeRoot=null;
        foreach(var n in nodes)
        {
            if (n==compose || n.Below(nav) || n.Below(header) || n.Below(composeRoot) || (area!=null && !n.Below(area)) ||
                n.Password || n.Name.Length==0 || n.Under(Kind.ToolBar) || n.Under(Kind.MenuBar)) continue;
            if (n.Type!=Kind.Text && n.Type!=Kind.Hyperlink) continue;
            if (n.Has("sr-only") || (n.Box.Width<=3 && n.Box.Height<=4))
            {
                if(RoleUser.IsMatch(n.Name)) {role="me"; roleKnown=true;}
                else if(RoleBot.IsMatch(n.Name)) {role="assistant"; roleKnown=true;}
                else roleKnown=false;
                boundary=true;
                continue;
            }
            if (n.Box.IsEmpty || n.Under(Kind.Button) || n.Under(Kind.Hyperlink) || n.Under(Kind.Edit) || n.Has("ProseMirror-")) continue;
            if (area==null && (n.Box.Left < (compose?.Box.Left??doc.Box.Left)-70 || n.Box.Top<doc.Box.Top+60 || n.Box.Top>(compose?.Box.Top??doc.Box.Bottom))) continue;
            if(TimeLabel.IsMatch(n.Name) && (n.Parent?.Has("text-xs")==true || n.Box.Width<62)) continue;
            if(!roleKnown && boundary) role=n.Box.Left>bounds.Left+bounds.Width*.34 && n.Box.Right>bounds.Left+bounds.Width*.72 ? "me":"assistant";
            if (lines.Count>0 && !boundary && lines[^1].Role==role && lines[^1].Text.Length<10000)
            {
                var glue = Math.Abs(previousTop-n.Box.Top)<5?"":"\n";
                lines[^1]=new Line(role,lines[^1].Text+glue+Clip(n.Name,12000));
            }
            else lines.Add(new Line(role,Clip(n.Name,12000)));
            boundary=false;previousTop=n.Box.Top;
        }
        int chars=0;earlier=false;
        for (var i=lines.Count-1;i>=0;i--)
        {
            chars+=lines[i].Text.Length;
            if (chars>100000 || lines.Count-i>130) {earlier=true;lines.RemoveRange(0,i+1);break;}
        }
        return lines;
    }

    private void Invoke(Node node)
    {
        selected.Check();
        if(!node.Element.Current.IsEnabled || node.Element.Current.Name.Trim()!=node.Name) throw new LinkError("changed");
        if (node.Element.TryGetCurrentPattern(InvokePattern.Pattern,out var p)) ((InvokePattern)p).Invoke();
        else if(node.Element.TryGetCurrentPattern(ExpandCollapsePattern.Pattern,out p))
        {
            var pat=(ExpandCollapsePattern)p;
            if(pat.Current.ExpandCollapseState==ExpandCollapseState.Collapsed) pat.Expand();
            else pat.Collapse();
        }
        else throw new LinkError("layout");
    }
    private void Input(Model model,string value,bool send)
    {
        var editor=model.Composer ?? throw new LinkError("no_editor");
        if(string.IsNullOrWhiteSpace(value)|| value.Length>8000 || value.Any(c=>char.IsControl(c)&&c!='\n'&&c!='\r'&&c!='\t')) throw new LinkError("invalid");
        selected.Check();
        string existing=Clean(Content(editor));
        if(existing.Length>0 && existing!=Clean(value)) throw new LinkError("draft");
        if (existing.Length==0)
        {
            if (!editor.Element.TryGetCurrentPattern(ValuePattern.Pattern,out var p) || ((ValuePattern)p).Current.IsReadOnly) throw new LinkError("no_editor");
            ((ValuePattern)p).SetValue(value);
        }
        if(!send) { if(Clean(Content(editor))!=Clean(value)) throw new LinkError("check_draft");return; }
        for(int retry=0; retry<5; retry++)
        {
            Thread.Sleep(115);
            var current=Read();
            if(current.State.Context!=model.State.Context || current.Composer==null || Clean(Content(current.Composer))!=Clean(value))
                throw new LinkError("check_draft");
            var submit=current.Nodes.LastOrDefault(n=>n.Enabled && NearComposer(n,current.Composer) && SendLabel.IsMatch(n.Name));
            if(submit==null) continue;
            if(Clean(Content(current.Composer))!=Clean(value)) throw new LinkError("check_draft");
            Invoke(submit);
            return;
        }
        throw new LinkError("check_draft");
    }
    private string FrameContext()
    {
        var p=Win.Title(selected.Handle);
        return Wire.Hash(selected.Pid+"|"+selected.Handle+"|"+p)[..20];
    }
    private object ExecuteInner(JsonElement input)
    {
        string op=input.Get("op");
        selected.Check(op=="restore");
        if(op=="restore")
        {
            if(Win.IsIconic(selected.Handle)) Win.ShowWindowAsync(selected.Handle,9);
            return new {done=true};
        }
        if(op=="frame")
        {
            using var frame=Win.Capture(selected);
            var bytes=Win.Jpeg(frame);
            var context=FrameContext();
            string token=Wire.Hash(context+"|"+frame.Width+"|"+frame.Height+"|"+Wire.Hash(bytes))[..32];
            lastFrame=token;fw=frame.Width;fh=frame.Height;lastFrameContext=context;frameAt=DateTime.UtcNow;
            return new { image=token==input.Get("previous")?null:bytes, width=fw,height=fh, token };
        }
        if (op=="tap" || (op=="scroll" && input.Get("token").Length>0))
        {
            if (lastFrame==null || input.Get("token")!=lastFrame || (DateTime.UtcNow-frameAt).TotalSeconds>10 ||
                FrameContext()!=lastFrameContext || !Win.GetClientRect(selected.Handle,out var rc) || rc.W!=fw || rc.H!=fh)
                throw new LinkError("changed");
            int x=(int)(input.Number("x")*(fw-1)),y=(int)(input.Number("y")*(fh-1));
            // Keep title-bar menus and system controls out of the remote pointer's range.
            if(y<Math.Max(25,fh*.042) || y>fh-4 || x<3 || x>fw-4) throw new LinkError("protected");
            int wheel=op=="scroll"? Wheel(input.Get("direction")):0;
            lastFrame=null;
            Win.PointAction(selected,x,y,wheel);
            return new {done=true};
        }
        var model=Read();
        if (op=="state") return model.State;
        if (input.Get("context")!=model.State.Context) throw new LinkError("changed");
        switch(op)
        {
            case "invoke":
                if (!model.Buttons.TryGetValue(input.Get("id"),out var button)) throw new LinkError("changed");
                Invoke(button);break;
            case "send":case "write":
                Input(model,input.Get("text",8000),op=="send");break;
            case "scroll":
                int delta=Wheel(input.Get("direction"));
                if(model.Area==null) throw new LinkError("layout");
                if (model.Area.Element.TryGetCurrentPattern(ScrollPattern.Pattern,out var obj))
                    ((ScrollPattern)obj).Scroll(ScrollAmount.NoAmount,delta>0?ScrollAmount.LargeDecrement:ScrollAmount.LargeIncrement);
                else
                {
                    var pt=new System.Drawing.Point(0,0);
                    if(!Win.ClientToScreen(selected.Handle,ref pt)) throw new LinkError("changed");
                    var r=model.Area.Box;
                    Win.PointAction(selected,(int)(r.Left+r.Width*.45)-pt.X,(int)(r.Top+r.Height*.45)-pt.Y,delta);
                }
                break;
            default: throw new LinkError("invalid");
        }
        lastFrame=null;
        return new {done=true};
    }
    private static int Wheel(string direction)=>direction switch {"up"=>480,"down"=>-480,_=>throw new LinkError("invalid")};
    public object Execute(JsonElement input)
    {
        try {return ExecuteInner(input);}
        catch(ElementNotAvailableException){throw new LinkError("changed");}
        catch(InvalidOperationException){throw new LinkError("layout");}
        catch(System.Runtime.InteropServices.COMException){throw new LinkError("unavailable");}
    }
}
